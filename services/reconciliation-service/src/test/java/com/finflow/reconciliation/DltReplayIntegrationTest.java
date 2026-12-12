package com.finflow.reconciliation;

import com.finflow.reconciliation.entity.DltReplayAudit;
import com.finflow.reconciliation.repository.DltReplayAuditRepository;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "finflow.security.issuer=finflow-test",
        "finflow.security.ttl=PT1H",
        "finflow.security.secret=finflow-test-secret-that-is-long-enough-32"
})
@AutoConfigureMockMvc
@WithMockUser(username = "admin.bob", roles = "ADMIN")
class DltReplayIntegrationTest {

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    private static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("apache/kafka:3.9.0"))
            .withEnv("KAFKA_LISTENERS", "PLAINTEXT://:9092,BROKER://:9093,CONTROLLER://:9094");

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DltReplayAuditRepository audits;

    @Test
    void adminCanReplayADeadLetteredTransactionEventAndItIsAudited() throws Exception {
        KafkaTemplate<String, String> template = producer();
        String dltTopic = "transaction-events.DLT";
        template.send(dltTopic, "txn-1",
                "{\"eventId\":\"e0c1f0d2-0000-4000-8000-000000000002\",\"eventType\":\"TransactionCreated\"}")
                .get(10, java.util.concurrent.TimeUnit.SECONDS);

        mockMvc.perform(post("/api/v1/admin/dlt/transaction-events/replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxRecords\":10}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceTopic").value("transaction-events"))
                .andExpect(jsonPath("$.dltTopic").value(dltTopic))
                .andExpect(jsonPath("$.replayed").value(1))
                .andExpect(jsonPath("$.failed").value(0));

        List<DltReplayAudit> rows = audits.findAll();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getStatus()).isEqualTo("REPLAYED");
        assertThat(rows.get(0).getReplayedBy()).isEqualTo("admin.bob");
        assertThat(rows.get(0).getSourceTopic()).isEqualTo("transaction-events");
    }

    @Test
    @WithMockUser(username = "ops.alice", roles = "OPERATOR")
    void operatorCannotReplayDeadLetters() throws Exception {
        mockMvc.perform(post("/api/v1/admin/dlt/transaction-events/replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxRecords\":10}"))
                .andExpect(status().isForbidden());
    }

    private static KafkaTemplate<String, String> producer() {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        ProducerFactory<String, String> factory = new DefaultKafkaProducerFactory<>(props);
        return new KafkaTemplate<>(factory);
    }
}
