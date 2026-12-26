package engine;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.clients.producer.*;
import org.apache.kafka.common.serialization.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.*;
import static engine.Policy.*;

@Component
@ConditionalOnProperty(name="kafka.bootstrap")
class StreamWorker implements SmartLifecycle {
    private final DecisionStore ledger;
    private final ObjectMapper json;
    private final String brokers;
    private volatile boolean running;
    private Thread thread;

    StreamWorker(DecisionStore ledger, ObjectMapper json, @org.springframework.beans.factory.annotation.Value("${kafka.bootstrap}") String brokers) {
        this.ledger = ledger;
        this.json = json;
        this.brokers = brokers;
    }

    public boolean isRunning() { return running; }

    public void start() {
        running = true;
        thread = Thread.ofPlatform().name("transaction-consumer").start(() -> {
            while (running) {
                try { consume(); }
                catch (Exception failure) {
                    System.err.println("Consumer restart after " + failure.getClass().getSimpleName());
                    try { Thread.sleep(1500); }
                    catch (InterruptedException interrupted) { return; }
                }
            }
        });
    }

    private void consume() throws Exception {
        var config = Map.<String,Object>of("bootstrap.servers", brokers, "group.id", "policy-v1",
                "enable.auto.commit", false, "auto.offset.reset", "earliest", "max.poll.records", 50);
        try (var input = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer());
             var output = new KafkaProducer<>(Map.<String,Object>of("bootstrap.servers", brokers, "acks", "all"),
                     new StringSerializer(), new StringSerializer())) {
            input.subscribe(List.of("transactions"));
            while (running) {
                var records = input.poll(Duration.ofMillis(500));
                for (var record : records) {
                    String ref = record.partition() + ":" + record.offset();
                    Event e;
                    try {
                        e = record.value()==null ? null : json.readValue(record.value(),Event.class);
                    } catch (JsonProcessingException invalid) { e = null; }
                    if (e == null) {
                        output.send(new ProducerRecord<>("rejected",ref,"INVALID_EVENT")).get();
                        continue;
                    }
                    String key = e.tenant() + ":" + e.id();
                    try {
                        String result = json.writeValueAsString(ledger.score(e));
                        output.send(new ProducerRecord<>("decisions",key,result)).get();
                    } catch (Ledger.Conflict conflict) {
                        output.send(new ProducerRecord<>("rejected",ref,"CONFLICT")).get();
                    }
                }
                if (!records.isEmpty()) input.commitSync();
            }
        }
    }

    public void stop() {
        running = false;
        try { thread.join(5000); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
    }
}
