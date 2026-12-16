package com.mraulio.gbcameramanager.telemetry;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

public class TelemetryQueueTest {

    private TelemetryQueue newQueue() throws Exception {
        File dir = Files.createTempDirectory("telemetry-queue-test").toFile();
        return new TelemetryQueue(new File(dir, "queue.jsonl"));
    }

    @Test
    public void emptyQueueHasSizeZero() throws Exception {
        TelemetryQueue queue = newQueue();
        assertEquals(0, queue.size());
        assertTrue(queue.takeBatch(10).isEmpty());
    }

    @Test
    public void appendIncrementsSize() throws Exception {
        TelemetryQueue queue = newQueue();
        queue.append("{\"name\":\"a\"}");
        queue.append("{\"name\":\"b\"}");
        queue.append("{\"name\":\"c\"}");
        assertEquals(3, queue.size());
    }

    @Test
    public void takeBatchReturnsOldestFirstUpToMax() throws Exception {
        TelemetryQueue queue = newQueue();
        for (int i = 0; i < 5; i++) {
            queue.append("{\"i\":" + i + "}");
        }
        List<String> batch = queue.takeBatch(2);
        assertEquals(2, batch.size());
        assertEquals("{\"i\":0}", batch.get(0));
        assertEquals("{\"i\":1}", batch.get(1));
        assertEquals(5, queue.size());
        assertEquals("{\"i\":2}", queue.takeBatch(10).get(2));
    }

    @Test
    public void removeFirstDropsOldestAndKeepsTheRest() throws Exception {
        TelemetryQueue queue = newQueue();
        for (int i = 0; i < 5; i++) {
            queue.append("{\"i\":" + i + "}");
        }
        queue.removeFirst(2);
        assertEquals(3, queue.size());
        assertEquals("{\"i\":2}", queue.takeBatch(1).get(0));
    }

    @Test
    public void clearEmptiesTheQueue() throws Exception {
        TelemetryQueue queue = newQueue();
        queue.append("{\"name\":\"a\"}");
        queue.clear();
        assertEquals(0, queue.size());
        assertTrue(queue.takeBatch(10).isEmpty());
    }

    @Test
    public void sizeSurvivesANewInstanceOnTheSameFile() throws Exception {
        File dir = Files.createTempDirectory("telemetry-queue-test").toFile();
        File file = new File(dir, "queue.jsonl");
        TelemetryQueue first = new TelemetryQueue(file);
        first.append("{\"name\":\"a\"}");
        first.append("{\"name\":\"b\"}");
        TelemetryQueue second = new TelemetryQueue(file);
        assertEquals(2, second.size());
        assertEquals("{\"name\":\"a\"}", second.takeBatch(1).get(0));
    }
}
