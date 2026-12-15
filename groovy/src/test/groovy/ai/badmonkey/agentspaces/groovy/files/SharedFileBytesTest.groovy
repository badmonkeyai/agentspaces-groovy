/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files

import ai.badmonkey.agentspaces.common.codec.CborCodec
import ai.badmonkey.agentspaces.groovy.console.files.SharedFile
import ai.badmonkey.agentspaces.space.local.SimpleSchemaRegistry
import org.junit.jupiter.api.Test

import java.util.HexFormat

import static org.assertj.core.api.Assertions.assertThat

/**
 * GP-L-03: {@code SharedFile} moved from the console into the library with its package and class name, so its
 * wire name and its bytes stay the same. The vector below is the CBOR the console's class wrote before the move
 * (computed 2026-12-14 from {@code console/src/main/java/.../console/files/SharedFile.java} with
 * {@code CborCodec.defaultCodec().toBytes}).
 */
class SharedFileBytesTest {

    static final SharedFile SAMPLE = new SharedFile('file-share', 'files/data/report.csv', 'report.csv',
            'bafkreigh2akiscaildcqabsyg3dfr6chu3fgpregiymsck7e7aqa4s52zy', 16L, 'text/csv', 1765700000000L)

    static final String BEFORE_THE_MOVE = 'bf686c6f636174696f6e6a66696c652d7368617265636b65797566696c65732f646174612f7265706f72742e637376646e616d656a7265706f72742e63737664726f6f74783b6261666b726569676832616b69736361696c646371616273796733646672366368753366677072656769796d73636b376537617161347335327a796473697a6510696d656469615479706568746578742f6373766873686172656441741b0000019b1bebd900ff'

    @Test
    void theEncodingIsTheOneTheConsoleWrote() {
        byte[] bytes = CborCodec.defaultCodec().toBytes(SAMPLE)
        assertThat(HexFormat.of().formatHex(bytes)).isEqualTo(BEFORE_THE_MOVE)
        assertThat(CborCodec.defaultCodec().fromDocument(HexFormat.of().parseHex(BEFORE_THE_MOVE), SharedFile)).isEqualTo(SAMPLE)
    }

    @Test
    void theWireNameKeepsTheConsolePackage() {
        assertThat(SharedFile.name).isEqualTo('ai.badmonkey.agentspaces.groovy.console.files.SharedFile')
        assertThat(new SimpleSchemaRegistry().register(SharedFile)).isEqualTo('ai.badmonkey.agentspaces.groovy.console.files.SharedFile#v1')
        assertThat(FileShareLimits.NOTICE_TYPE).isEqualTo('ai.badmonkey.agentspaces.groovy.console.files.SharedFile#v1')
        assertThat(SharedFile.recordComponents*.name).containsExactly('location', 'key', 'name', 'root', 'size', 'mediaType', 'sharedAt')
    }
}
