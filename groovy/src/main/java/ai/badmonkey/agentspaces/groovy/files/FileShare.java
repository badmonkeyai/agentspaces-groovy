/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

import ai.badmonkey.agentspaces.api.space.EntryHandle;
import ai.badmonkey.agentspaces.api.space.Lease;
import ai.badmonkey.agentspaces.api.space.Matchers;
import ai.badmonkey.agentspaces.api.space.Space;
import ai.badmonkey.agentspaces.api.space.Template;
import ai.badmonkey.agentspaces.common.id.PeerId;
import ai.badmonkey.agentspaces.content.Content;
import ai.badmonkey.agentspaces.content.tree.TreeFetch;
import ai.badmonkey.agentspaces.groovy.console.files.SharedFile;
import ai.badmonkey.agentspaces.pdt.NodeStore;
import ai.badmonkey.agentspaces.pdt.Pdt;
import ai.badmonkey.agentspaces.pdt.blob.FileEntry;
import ai.badmonkey.agentspaces.pdt.blob.PBlob;
import ai.badmonkey.agentspaces.pdt.refs.Ref;
import ai.badmonkey.agentspaces.pdt.values.PMap;
import ai.badmonkey.agentspaces.runtime.FleetContext;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Shares, lists, fetches and removes files through a group's {@code file-share} map (srad/agentspaces-gradle.md
 * §3.8, srad/fileshare.md §3 and §4). A share chunks each file into a {@code PBlob} in the peer's node store,
 * holds each changed root, swaps the map once for the batch, and then writes one {@code SharedFile} notice per
 * changed key. A list reads the merged map under {@code <space>/} and joins it with the space's live notices. A
 * fetch selects keys by path or pattern, fetches each blob's tree from its holders, verifying every node, and
 * writes each file through a temporary file and an atomic move. A remove dissocs keys and cancels this process's
 * notices for them.
 *
 * <p>Paths are the part of a key after {@code <space>/}. Patterns follow {@code *}, {@code ?}, {@code **}, a
 * trailing {@code /} for a directory, and {@code \} to escape; {@link #literal} turns a path into a pattern that
 * matches only itself.
 */
public final class FileShare {

    private static final int COPY_BUFFER = 64 * 1024;

    private final FleetContext context;
    private final Content content;
    private final Pdt pdt;

    private FileShare(FleetContext context, Content content, Pdt pdt) {
        this.context = context;
        this.content = content;
        this.pdt = pdt;
    }

    /**
     * The file API over a group.
     *
     * @param context the group's context, with the persistent trees and the content swarm
     * @return the API
     * @throws FileShareUnavailableException when the peer runs without one of them
     */
    public static FileShare over(FleetContext context) {
        Objects.requireNonNull(context, "context");
        Pdt pdt = context.pdt().orElseThrow(() -> new FileShareUnavailableException(FileShareUnavailableException.PDT,
                "file sharing needs the persistent trees on this peer: set agentspaces.pdt.enabled: true"));
        Content content = context.content().orElseThrow(() -> new FileShareUnavailableException(FileShareUnavailableException.CONTENT,
                "file sharing needs the content swarm on this peer: set agentspaces.content.enabled: true"));
        return new FileShare(context, content, pdt);
    }

    /** The group's context. */
    public FleetContext context() {
        return context;
    }

    /**
     * Checks a file for sharing and derives its path (srad/fileshare.md §4.1 step 1, GP-F-03).
     *
     * @param project the project directory
     * @param file    the file
     * @return the checked file
     * @throws IllegalArgumentException naming the file when it is a symbolic link, not a regular file, outside
     *                                  the project, or larger than {@link FileShareLimits#MAX_FILE_BYTES}
     */
    public static Inspected inspect(Path project, Path file) {
        return inspect(Source.of(project, file));
    }

    /**
     * Checks a source for sharing and derives its path (GP-F-02, GP-F-03).
     *
     * @param source the source
     * @return the checked file
     * @throws IllegalArgumentException naming the file when it is refused
     */
    public static Inspected inspect(Source source) {
        Objects.requireNonNull(source, "source");
        Path file = source.file();
        try {
            Path root = source.project().toRealPath();
            if (Files.isSymbolicLink(file)) {
                throw notRegular(file);
            }
            Path real = file.toRealPath();
            if (!real.startsWith(root) || real.equals(root) || !Files.isRegularFile(real, LinkOption.NOFOLLOW_LINKS)) {
                throw notRegular(file);
            }
            long size = Files.size(real);
            if (size > FileShareLimits.MAX_FILE_BYTES) {
                throw new IllegalArgumentException("File sharing supports files up to 64 MiB (" + file + " holds " + size + " bytes)");
            }
            String path;
            if (source.prefix() == null) {
                path = SafePaths.relative(root, real);
            } else {
                Path base = source.base().toRealPath();
                if (!real.startsWith(base) || real.equals(base)) {
                    throw new IllegalArgumentException("Share a file under " + source.base() + " when you give a prefix (" + file + ")");
                }
                String relative = SafePaths.relative(base, real);
                path = source.prefix().isEmpty() ? relative : source.prefix() + "/" + relative;
            }
            SafePaths.check(path);
            return new Inspected(real, path, real.getFileName().toString(), size, MediaTypes.of(real), modeOf(real));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": " + e.getMessage(), e);
        }
    }

    /**
     * Shares a batch of files into a space. Every source is checked before any work starts. The batch swaps the
     * map once for all added and changed keys, after every changed root is held, and writes the notices after
     * the swap. A key whose entry already names the same blob gets no assoc, and gets a notice only when no live
     * notice in the space names its root (GP-F-04). A batch with nothing changed does no swap.
     *
     * @param space   the space; keys are {@code <space>/<path>}
     * @param files   the sources
     * @param options the options, or null for the defaults
     * @return what the share did
     * @throws IllegalArgumentException when a source is refused, two sources take one path, a file grows past
     *                                  64 MiB while it is read, or the batch passes its cap
     */
    public Shared share(String space, List<Source> files, ShareOptions options) {
        SafePaths.checkSpace(space);
        Objects.requireNonNull(files, "files");
        ShareOptions opts = options == null ? ShareOptions.defaults() : options;
        if (files.isEmpty()) {
            return new Shared(space, List.of(), false);
        }
        List<Inspected> inspected = new ArrayList<>(files.size());
        Set<String> paths = new HashSet<>();
        long claimed = 0;
        for (Source source : files) {
            Inspected one = inspect(source);
            if (!paths.add(one.path())) {
                throw new IllegalArgumentException("two files take the path " + one.key(space) + " in one share");
            }
            claimed += one.size();
            inspected.add(one);
        }
        if (claimed > opts.maxTotalBytes()) {
            throw new IllegalArgumentException("the share holds " + claimed + " bytes, past its cap of " + opts.maxTotalBytes());
        }
        Space target = context.group().space(space);

        // chunk every file before the map changes, counting while reading (srad/fileshare.md §3.2)
        NodeStore store = pdt.store();
        long[] total = {0};
        List<FileEntry> entries = new ArrayList<>(inspected.size());
        for (Inspected one : inspected) {
            PBlob blob;
            try (InputStream in = new Counted(Files.newInputStream(one.file()), one.file(), total, opts.maxTotalBytes())) {
                blob = PBlob.of(in, store);
            } catch (LimitExceeded e) {
                throw new IllegalArgumentException(e.getMessage(), e);
            } catch (UncheckedIOException e) {
                if (e.getCause() instanceof LimitExceeded limit) {
                    throw new IllegalArgumentException(limit.getMessage(), limit);
                }
                throw e;
            } catch (IOException e) {
                throw new UncheckedIOException("cannot read " + one.file() + ": " + e.getMessage(), e);
            }
            entries.add(new FileEntry(blob.root(), blob.size(), one.mode(), one.mediaType()));
        }

        // drop the keys whose entry already names the blob; hold every changed root (S2 step 3)
        Ref<PMap<String, FileEntry>> ref = map();
        PMap<String, FileEntry> current = ref.deref();
        List<Shared.Change> changes = new ArrayList<>(inspected.size());
        Map<String, FileEntry> changed = new LinkedHashMap<>();
        Set<String> held = content.treeRoots();
        Set<String> holding = new LinkedHashSet<>();
        for (int i = 0; i < inspected.size(); i++) {
            String key = inspected.get(i).key(space);
            FileEntry entry = entries.get(i);
            Optional<FileEntry> existing = current.get(key);
            Shared.Change change = existing.isEmpty() ? Shared.Change.ADDED
                    : existing.get().equals(entry) ? Shared.Change.UNCHANGED : Shared.Change.CHANGED;
            changes.add(change);
            if (change != Shared.Change.UNCHANGED) {
                changed.put(key, entry);
                holding.add(entry.root());
            } else if (!held.contains(entry.root())) {
                holding.add(entry.root());
            }
        }
        for (String root : holding) {
            content.holdTree(root);
        }
        boolean swapped = false;
        if (!changed.isEmpty()) {
            ref.swap(map -> {
                PMap<String, FileEntry> next = map;
                for (Map.Entry<String, FileEntry> e : changed.entrySet()) {
                    next = next.assoc(e.getKey(), e.getValue());
                }
                return next;
            });
            swapped = true;
        }

        // one notice per changed key, after the swap (S2 step 5)
        Map<String, NoticeRow> live = changes.contains(Shared.Change.UNCHANGED) ? notices(target) : Map.of();
        List<Shared.Item> items = new ArrayList<>(inspected.size());
        for (int i = 0; i < inspected.size(); i++) {
            Inspected one = inspected.get(i);
            FileEntry entry = entries.get(i);
            String key = one.key(space);
            String noticeId;
            NoticeRow notice = live.get(key);
            if (changes.get(i) == Shared.Change.UNCHANGED && notice != null && entry.root().equals(notice.value.root())) {
                noticeId = notice.entryId;
            } else {
                noticeId = writeNotice(target, key, one.name(), entry);
            }
            items.add(new Shared.Item(key, one.path(), one.file(), entry.root(), entry.size(), entry.mode(), entry.mediaType(),
                    changes.get(i), noticeId));
        }
        return new Shared(space, items, swapped);
    }

    /**
     * Lists the keys of the merged map under a space, joined with the space's newest live notice for each.
     *
     * @param space  the space
     * @param prefix a path prefix inside the space, or null or empty for every key
     * @param limit  the most rows to return, in key order
     * @return the rows
     */
    public List<Listed> list(String space, String prefix, int limit) {
        SafePaths.checkSpace(space);
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
        String spacePrefix = space + "/";
        String keyPrefix = spacePrefix + (prefix == null ? "" : prefix);
        Map<String, NoticeRow> notices = notices(space);
        TreeMap<String, FileEntry> selected = new TreeMap<>();
        forEachEntry(map().deref(), (key, entry) -> {
            if (key.startsWith(keyPrefix) && key.length() > spacePrefix.length()) {
                selected.put(key, entry);
            }
        });
        List<Listed> out = new ArrayList<>(Math.min(limit, selected.size()));
        for (Map.Entry<String, FileEntry> e : selected.entrySet()) {
            if (out.size() == limit) {
                break;
            }
            FileEntry entry = e.getValue();
            NoticeRow row = notices.get(e.getKey());
            Listed.Notice notice = row == null ? null : new Listed.Notice(row.entryId, row.value.name(), row.value.root(),
                    row.value.sharedAt(), row.sharer == null ? null : row.sharer.value(),
                    row.sharer != null && row.sharer.equals(context.peerId()));
            out.add(new Listed(e.getKey(), e.getKey().substring(spacePrefix.length()), entry.root(), entry.size(), entry.mode(),
                    entry.mediaType(), notice));
        }
        return out;
    }

    /**
     * Fetches files into a destination. Each selected key's path must pass {@link SafePaths} and stay inside the
     * destination. The blob's tree comes from its holders, every node verified against its CID, and the bytes go
     * to a temporary file beside the target, counted against the entry's size and 64 MiB, then move into place
     * atomically. A file already in place with the shared content stays as it is. Symbolic-link entries are
     * skipped. The fetch stops before writing past {@link FetchOptions#maxTotalBytes()}.
     *
     * @param space       the space
     * @param paths       paths or patterns inside the space
     * @param destination the directory to write under
     * @param options     the options, or null for the defaults
     * @return what the fetch did
     */
    public Fetched fetch(String space, Collection<String> paths, Path destination, FetchOptions options) {
        SafePaths.checkSpace(space);
        Objects.requireNonNull(destination, "destination");
        FetchOptions opts = options == null ? FetchOptions.defaults() : options;
        KeyPatterns include = KeyPatterns.of(paths);
        KeyPatterns exclude = opts.exclude().isEmpty() ? null : KeyPatterns.of(opts.exclude());
        String spacePrefix = space + "/";
        TreeMap<String, FileEntry> selected = new TreeMap<>();
        forEachEntry(map().deref(), (key, entry) -> {
            if (key.startsWith(spacePrefix)) {
                String path = key.substring(spacePrefix.length());
                if (include.matches(path) && (exclude == null || !exclude.matches(path))) {
                    selected.put(key, entry);
                }
            }
        });
        Map<String, NoticeRow> notices = notices(space);
        List<Fetched.Item> written = new ArrayList<>();
        List<Fetched.Item> unchanged = new ArrayList<>();
        List<Refusal> refused = new ArrayList<>();
        List<Refusal> skipped = new ArrayList<>();
        for (String exact : include.exact()) {
            String key = spacePrefix + exact;
            if (!selected.containsKey(key) && (exclude == null || !exclude.matches(exact))) {
                refused.add(new Refusal(key, "no file is shared under " + SafePaths.quote(key), null));
            }
        }
        long bytes = 0;
        String stopped = null;
        for (Map.Entry<String, FileEntry> e : selected.entrySet()) {
            String key = e.getKey();
            String path = key.substring(spacePrefix.length());
            FileEntry entry = e.getValue();
            NoticeRow notice = notices.get(key);
            String writer = notice == null || notice.sharer == null ? null : notice.sharer.value();
            if (stopped != null) {
                refused.add(new Refusal(key, stopped, writer));
                continue;
            }
            Path target;
            try {
                target = SafePaths.resolve(destination, path);
            } catch (IllegalArgumentException refusal) {
                refused.add(new Refusal(key, refusal.getMessage(), writer));
                continue;
            }
            if (FileEntry.SYMLINK.equals(entry.mode())) {
                skipped.add(new Refusal(key, "a symbolic link; a fetch writes no links", writer));
                continue;
            }
            if (entry.size() > FileShareLimits.MAX_FILE_BYTES) {
                refused.add(new Refusal(key, "the entry claims " + entry.size() + " bytes, past the 64 MiB limit", writer));
                continue;
            }
            try {
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                    if (Files.isSymbolicLink(target) || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                        refused.add(new Refusal(key, target + " exists and is not a regular file", writer));
                        continue;
                    }
                    if (Files.size(target) == entry.size() && rootOf(target).equals(entry.root())) {
                        setMode(target, entry, opts);
                        unchanged.add(new Fetched.Item(key, path, target, entry.root(), entry.size()));
                        continue;
                    }
                    if (!opts.overwrite()) {
                        refused.add(new Refusal(key, target + " exists with other content and overwrite is off", writer));
                        continue;
                    }
                }
            } catch (IOException | UncheckedIOException failure) {
                refused.add(new Refusal(key, "cannot read " + target + ": " + failure.getMessage(), writer));
                continue;
            }
            if (bytes + entry.size() > opts.maxTotalBytes()) {
                stopped = "the fetch stopped before writing past its cap of " + opts.maxTotalBytes() + " bytes";
                refused.add(new Refusal(key, stopped, writer));
                continue;
            }
            try {
                Optional<String> failure = awaitTree(entry.root(), notice, opts.timeout());
                if (failure.isPresent()) {
                    refused.add(new Refusal(key, failure.get(), writer));
                    continue;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                stopped = "the fetch was interrupted";
                refused.add(new Refusal(key, stopped, writer));
                continue;
            }
            try {
                write(entry, destination, target, opts);
                bytes += entry.size();
                written.add(new Fetched.Item(key, path, target, entry.root(), entry.size()));
            } catch (IOException | RuntimeException failure) {
                refused.add(new Refusal(key, failure.getMessage() == null ? failure.toString() : failure.getMessage(), writer));
            }
        }
        return new Fetched(space, destination, written, unchanged, refused, skipped, bytes);
    }

    /**
     * Removes keys from the map with one swap and cancels this process's live notices for them. Notices this
     * peer wrote from an earlier process lapse with their lease; {@link Removed#noticesLeft()} counts them.
     *
     * @param space the space
     * @param paths paths or patterns inside the space
     * @return what the remove did
     */
    public Removed remove(String space, Collection<String> paths) {
        SafePaths.checkSpace(space);
        KeyPatterns selection = KeyPatterns.of(paths);
        String spacePrefix = space + "/";
        List<String> keys = new ArrayList<>();
        forEachEntry(map().deref(), (key, entry) -> {
            if (key.startsWith(spacePrefix) && selection.matches(key.substring(spacePrefix.length()))) {
                keys.add(key);
            }
        });
        keys.sort(Comparator.naturalOrder());
        if (keys.isEmpty()) {
            return new Removed(space, List.of(), false, 0, 0);
        }
        map().swap(map -> {
            PMap<String, FileEntry> next = map;
            for (String key : keys) {
                next = next.dissoc(key);
            }
            return next;
        });
        Space target = spaceOrNull(space);
        if (target == null) {
            return new Removed(space, keys, true, 0, 0);
        }
        long now = System.currentTimeMillis();
        int cancelled = 0;
        Set<String> cancelledIds = new HashSet<>();
        for (String key : keys) {
            EntryHandle handle = Notices.take(target, key, now);
            if (handle != null) {
                try {
                    handle.cancel();
                    cancelled++;
                    cancelledIds.add(String.valueOf(handle.entryId()));
                } catch (RuntimeException lapsed) {
                    // the notice ended on its own
                }
            }
        }
        Set<String> removed = new HashSet<>(keys);
        int left = 0;
        for (NoticeRow row : noticeRows(target)) {
            if (removed.contains(row.value.key()) && context.peerId().equals(row.sharer) && !cancelledIds.contains(row.entryId)) {
                left++;
            }
        }
        return new Removed(space, keys, true, cancelled, left);
    }

    /**
     * A pattern that matches only the path given, for a path that holds {@code *} or {@code ?}.
     *
     * @param path a path inside a space
     * @return the escaped pattern
     */
    public static String literal(String path) {
        return KeyPatterns.literal(Objects.requireNonNull(path, "path"));
    }

    // ------------------------------------------------------------------ internals

    private Ref<PMap<String, FileEntry>> map() {
        return pdt.treeRef(FileShareLimits.MAP_NAME);
    }

    private String writeNotice(Space target, String key, String name, FileEntry entry) {
        long now = System.currentTimeMillis();
        Map<String, String> tags = new LinkedHashMap<>();
        tags.put("location", FileShareLimits.LOCATION);
        tags.put("key", key);
        SharedFile notice = new SharedFile(FileShareLimits.LOCATION, key, name, entry.root(), entry.size(), entry.mediaType(), now);
        EntryHandle handle = target.write(notice, Lease.of(FileShareLimits.NOTICE_LEASE), tags);
        EntryHandle previous = Notices.put(target, key, handle, now);
        if (previous != null) {
            try {
                previous.cancel();
            } catch (RuntimeException lapsed) {
                // the earlier notice ended on its own
            }
        }
        return String.valueOf(handle.entryId());
    }

    private Optional<String> awaitTree(String root, NoticeRow notice, Duration timeout) throws InterruptedException {
        Set<PeerId> prefer = notice == null || notice.sharer == null ? Set.of() : Set.of(notice.sharer);
        TreeFetch fetch = content.fetchTree(root, List.of(),
                new ai.badmonkey.agentspaces.content.FetchOptions(timeout, prefer, Set.of()));
        if (!fetch.await(timeout)) {
            return Optional.of("no holder delivered the blob " + root + " within " + timeout.toSeconds() + " s");
        }
        if (fetch.failure().isPresent()) {
            Throwable failure = fetch.failure().get();
            return Optional.of("fetching " + root + " failed: " + (failure.getMessage() == null ? failure : failure.getMessage()));
        }
        if (!fetch.complete()) {
            return Optional.of("fetching " + root + " ended before the tree was complete");
        }
        return Optional.empty();
    }

    private void write(FileEntry entry, Path destination, Path target, FetchOptions opts) throws IOException {
        PBlob blob = PBlob.load(pdt.store(), entry.root());
        if (blob.size() != entry.size()) {
            throw new IOException("the blob holds " + blob.size() + " bytes where the entry says " + entry.size());
        }
        SafePaths.createDirectories(destination, target);
        Path temp = target.resolveSibling("." + target.getFileName() + "." + UUID.randomUUID() + ".part");
        boolean moved = false;
        try {
            long count = 0;
            try (InputStream in = blob.open(0, blob.size());
                 OutputStream out = Files.newOutputStream(temp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[COPY_BUFFER];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    count += n;
                    if (count > entry.size() || count > FileShareLimits.MAX_FILE_BYTES) {
                        throw new IOException("the blob runs past the " + entry.size() + " bytes its entry claims");
                    }
                    out.write(buffer, 0, n);
                }
            }
            if (count != entry.size()) {
                throw new IOException("the blob held " + count + " bytes where the entry says " + entry.size());
            }
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            setMode(temp, entry, opts);
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved) {
                Files.deleteIfExists(temp);
            }
        }
    }

    private static void setMode(Path file, FileEntry entry, FetchOptions opts) throws IOException {
        if (!opts.preserveMode() || !FileEntry.EXECUTABLE.equals(entry.mode()) || !posix()) {
            return;
        }
        Set<PosixFilePermission> permissions = new HashSet<>(Files.getPosixFilePermissions(file, LinkOption.NOFOLLOW_LINKS));
        permissions.add(PosixFilePermission.OWNER_EXECUTE);
        if (permissions.contains(PosixFilePermission.GROUP_READ)) {
            permissions.add(PosixFilePermission.GROUP_EXECUTE);
        }
        if (permissions.contains(PosixFilePermission.OTHERS_READ)) {
            permissions.add(PosixFilePermission.OTHERS_EXECUTE);
        }
        Files.setPosixFilePermissions(file, permissions);
    }

    private static String modeOf(Path real) throws IOException {
        if (posix() && Files.getPosixFilePermissions(real).contains(PosixFilePermission.OWNER_EXECUTE)) {
            return FileEntry.EXECUTABLE;
        }
        return FileEntry.REGULAR;
    }

    private static boolean posix() {
        return FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
    }

    private static String rootOf(Path file) {
        return PBlob.of(file, NodeStore.inMemory()).root();
    }

    private static IllegalArgumentException notRegular(Path file) {
        return new IllegalArgumentException("Share a regular file inside the project; symbolic links are not uploaded (" + file + ")");
    }

    private interface EntryVisitor {
        void visit(String key, FileEntry entry);
    }

    /** Visits every entry that decodes; another writer's malformed value is skipped. */
    private static void forEachEntry(PMap<String, FileEntry> map, EntryVisitor visitor) {
        Iterator<Map.Entry<String, FileEntry>> entries = map.iterator();
        while (entries.hasNext()) {
            Map.Entry<String, FileEntry> entry;
            try {
                entry = entries.next();
            } catch (RuntimeException malformed) {
                continue;
            }
            visitor.visit(entry.getKey(), entry.getValue());
        }
    }

    private Space spaceOrNull(String space) {
        try {
            return context.group().space(space);
        } catch (RuntimeException unknown) {
            return null;
        }
    }

    /** The newest live notice per key in a space, or none when this peer does not hold the space. */
    private Map<String, NoticeRow> notices(String space) {
        Space target = spaceOrNull(space);
        return target == null ? Map.of() : notices(target);
    }

    private Map<String, NoticeRow> notices(Space target) {
        Map<String, NoticeRow> newest = new HashMap<>();
        for (NoticeRow row : noticeRows(target)) {
            NoticeRow seen = newest.get(row.value.key());
            if (seen == null || row.value.sharedAt() >= seen.value.sharedAt()) {
                newest.put(row.value.key(), row);
            }
        }
        return newest;
    }

    private static List<NoticeRow> noticeRows(Space target) {
        Template<SharedFile> template = Template.of(SharedFile.class).whereTag("location", Matchers.eq(FileShareLimits.LOCATION));
        List<NoticeRow> rows = new ArrayList<>();
        try {
            for (Space.Entry<SharedFile> e : target.readAllEntries(template, FileShareLimits.NOTICE_READ_LIMIT)) {
                if (e.value() != null && e.value().key() != null) {
                    rows.add(new NoticeRow(String.valueOf(e.entryId()), e.value(), e.issuer() == null ? null : e.issuer().peer()));
                }
            }
        } catch (UnsupportedOperationException noEntries) {
            for (Space.Issued<SharedFile> e : target.readAllIssued(template, FileShareLimits.NOTICE_READ_LIMIT)) {
                if (e.entry() != null && e.entry().key() != null) {
                    rows.add(new NoticeRow(null, e.entry(), e.issuer() == null ? null : e.issuer().peer()));
                }
            }
        }
        return rows;
    }

    private record NoticeRow(String entryId, SharedFile value, PeerId sharer) {
    }

    /** A file read past a limit. */
    private static final class LimitExceeded extends IOException {
        private static final long serialVersionUID = 1L;

        LimitExceeded(String message) {
            super(message);
        }
    }

    /** Counts the bytes of one file against 64 MiB and of the batch against its cap, while reading. */
    private static final class Counted extends FilterInputStream {
        private final Path file;
        private final long[] total;
        private final long maxTotal;
        private long count;

        Counted(InputStream in, Path file, long[] total, long maxTotal) {
            super(in);
            this.file = file;
            this.total = total;
            this.maxTotal = maxTotal;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                add(1);
            }
            return b;
        }

        @Override
        public int read(byte[] bytes, int off, int len) throws IOException {
            int n = super.read(bytes, off, len);
            if (n > 0) {
                add(n);
            }
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            long skipped = super.skip(n);
            if (skipped > 0) {
                add(skipped);
            }
            return skipped;
        }

        private void add(long n) throws LimitExceeded {
            count += n;
            total[0] += n;
            if (count > FileShareLimits.MAX_FILE_BYTES) {
                throw new LimitExceeded(file + " grew beyond the 64 MiB sharing limit");
            }
            if (total[0] > maxTotal) {
                throw new LimitExceeded("the share read past its cap of " + maxTotal + " bytes at " + file);
            }
        }
    }
}
