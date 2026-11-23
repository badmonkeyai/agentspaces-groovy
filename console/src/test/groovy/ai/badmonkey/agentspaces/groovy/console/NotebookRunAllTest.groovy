/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import javax.swing.SwingUtilities
import java.util.concurrent.*
import static org.assertj.core.api.Assertions.*
class NotebookRunAllTest {
    @Test @Timeout(10L) void runsInOrderAfterCompletionAndTwoSecondPause(){
        def first=new CompletableFuture(),second=new CompletableFuture()
        List starts=new CopyOnWriteArrayList(),flashes=new CopyOnWriteArrayList()
        Map times=new ConcurrentHashMap();NotebookRunAll runner;CompletableFuture done
        SwingUtilities.invokeAndWait{
            runner=new NotebookRunAll({['a','b']},{page->starts.add(page);times[page]=System.nanoTime();page=='a'?first:second},{page->flashes.add(page);times['finished-'+page]=System.nanoTime()},{text,running->})
            done=runner.start();assertThat(runner.start()).isSameAs(done)
        }
        assertThat(starts).containsExactly('a')
        first.complete(null)
        ConsolePeerTest.until{starts.size()==2}
        assertThat(starts).containsExactly('a','b')
        assertThat(TimeUnit.NANOSECONDS.toMillis(times.b-times['finished-a'])).isGreaterThanOrEqualTo(1950L)
        second.complete(null);done.get(3,TimeUnit.SECONDS)
        assertThat(flashes).containsExactly('a','b')
        SwingUtilities.invokeAndWait{runner.close()}
    }
    @Test @Timeout(5L) void failureStopsTheRemainingQueueAndCloseCancelsThePause(){
        NotebookRunAll runner;CompletableFuture done
        List starts=[]
        SwingUtilities.invokeAndWait{
            runner=new NotebookRunAll({['a','b']},{page->starts.add(page);CompletableFuture.failedFuture(new IllegalStateException('bad cell'))},{page->fail('Failed notebook must not flash green')},{text,running->})
            done=runner.start()
        }
        assertThatThrownBy{done.get(2,TimeUnit.SECONDS)}.hasRootCauseMessage('bad cell')
        assertThat(starts).containsExactly('a')
        def finished=new CountDownLatch(1);starts.clear()
        SwingUtilities.invokeAndWait{
            runner=new NotebookRunAll({['a','b']},{page->starts.add(page);CompletableFuture.completedFuture(null)},{page->finished.countDown()},{text,running->})
            done=runner.start()
        }
        assertThat(finished.await(2,TimeUnit.SECONDS)).isTrue()
        SwingUtilities.invokeAndWait{runner.close()}
        assertThat(done.cancelled).isTrue()
        assertThat(starts).containsExactly('a')
    }
}
