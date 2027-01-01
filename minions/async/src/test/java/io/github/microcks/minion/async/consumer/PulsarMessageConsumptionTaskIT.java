/*
 * Copyright The Microcks Authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.microcks.minion.async.consumer;

import io.github.microcks.minion.async.AsyncTestSpecification;

import org.apache.pulsar.client.api.Producer;
import org.apache.pulsar.client.api.PulsarClient;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.pulsar.PulsarContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * This is an integration test case using <a href="https://testcontainers.com/">Testcontainers</a> to test
 * {@link PulsarMessageConsumptionTask} class.
 * @author Malay Dewangan
 */
@Testcontainers
class PulsarMessageConsumptionTaskIT {

   private static final String MESSAGE = "{\"message\": \"Hello from Microcks\"}";

   @Container
   private static final PulsarContainer pulsarContainer = new PulsarContainer(
         DockerImageName.parse("apachepulsar/pulsar:4.2.4"));

   @Test
   void shouldAcceptOnlyWellFormedEndpoints() {
      assertTrue(PulsarMessageConsumptionTask.acceptEndpoint("pulsar://localhost:6650/UsersignedupAPI-0.1.1-user"));
      assertTrue(PulsarMessageConsumptionTask.acceptEndpoint("pulsar://mypulsar.acme.com/public/default/user"));
      assertTrue(PulsarMessageConsumptionTask
            .acceptEndpoint("pulsar://localhost:6650/non-persistent://public/default/user"));

      assertFalse(PulsarMessageConsumptionTask.acceptEndpoint("pulsar://localhost:6650"));
      assertFalse(PulsarMessageConsumptionTask.acceptEndpoint("pulsar://localhost:port/user"));
      assertFalse(PulsarMessageConsumptionTask.acceptEndpoint("nats://localhost:4222/user"));
   }

   @Test
   void shouldReceiveMessageWithPropertiesCorrectly() throws Exception {
      // Arrange.
      long secondsToWait = Duration.ofSeconds(2).toMillis();
      AsyncTestSpecification specification = new AsyncTestSpecification();
      specification.setEndpointUrl(pulsarContainer.getPulsarBrokerUrl() + "/microcks-test");
      specification.setTimeoutMS(secondsToWait + 2000);
      PulsarMessageConsumptionTask task = new PulsarMessageConsumptionTask(specification);

      // Subscription starts at latest position: wait for the task to subscribe before publishing.
      new Thread(() -> {
         try (PulsarClient client = PulsarClient.builder().serviceUrl(pulsarContainer.getPulsarBrokerUrl()).build();
               Producer<byte[]> producer = client.newProducer().topic("microcks-test").create()) {
            Thread.sleep(secondsToWait);
            producer.newMessage().value(MESSAGE.getBytes(StandardCharsets.UTF_8)).property("traceId", "abc-123").send();
         } catch (Exception e) {
            throw new RuntimeException("Error while publishing message to topic", e);
         }
      }).start();

      // Act.
      List<ConsumedMessage> messages = task.call();

      // Assert.
      assertEquals(1, messages.size());
      assertEquals(MESSAGE, new String(messages.get(0).getPayload(), StandardCharsets.UTF_8));
      assertEquals("traceId", messages.get(0).getHeaders().iterator().next().getName());
      assertEquals("abc-123", messages.get(0).getHeaders().iterator().next().getValues().iterator().next());
   }
}
