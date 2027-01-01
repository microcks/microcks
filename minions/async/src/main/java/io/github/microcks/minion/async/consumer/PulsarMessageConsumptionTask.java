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

import io.github.microcks.domain.Header;
import io.github.microcks.minion.async.AsyncTestSpecification;

import org.apache.pulsar.client.api.AuthenticationFactory;
import org.apache.pulsar.client.api.ClientBuilder;
import org.apache.pulsar.client.api.Consumer;
import org.apache.pulsar.client.api.Message;
import org.apache.pulsar.client.api.PulsarClient;
import org.apache.pulsar.client.api.PulsarClientException;
import org.apache.pulsar.client.api.SubscriptionMode;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An implementation of <code>MessageConsumptionTask</code> that consumes a topic on an Apache Pulsar broker. Endpoint
 * URL should be specified using the following form: <code>pulsar://{brokerhost[:port]}/{topic}</code> where
 * <code>topic</code> is a short name or a fully qualified one like
 * <code>non-persistent://tenant/namespace/topic</code>.
 * @author Malay Dewangan
 */
public class PulsarMessageConsumptionTask implements MessageConsumptionTask {

   /** Get a JBoss logging logger. */
   private final Logger logger = Logger.getLogger(getClass());

   /** The string for Regular Expression that helps validating acceptable endpoints. */
   public static final String ENDPOINT_PATTERN_STRING = "pulsar://(?<brokerUrl>[^:/]+(:\\d+)?)/(?<topic>.+)";
   /** The Pattern for matching groups within the endpoint regular expression. */
   public static final Pattern ENDPOINT_PATTERN = Pattern.compile(ENDPOINT_PATTERN_STRING);

   private final AsyncTestSpecification specification;

   private PulsarClient client;

   private Consumer<byte[]> consumer;

   /**
    * Create a new consumption task from an Async test specification.
    * @param testSpecification The specification holding endpointURL and timeout.
    */
   public PulsarMessageConsumptionTask(AsyncTestSpecification testSpecification) {
      this.specification = testSpecification;
   }

   /**
    * Convenient static method for checking if this implementation will accept endpoint.
    * @param endpointUrl The endpoint URL to validate
    * @return True if endpointUrl can be used for connecting and consuming on endpoint
    */
   public static boolean acceptEndpoint(String endpointUrl) {
      return endpointUrl != null && endpointUrl.matches(ENDPOINT_PATTERN_STRING);
   }

   @Override
   public List<ConsumedMessage> call() throws Exception {
      if (consumer == null) {
         initializePulsarConsumer();
      }
      List<ConsumedMessage> messages = new ArrayList<>();

      long timeoutTime = System.currentTimeMillis() + specification.getTimeoutMS();

      // Poll messages until timeout.
      long remaining;
      while ((remaining = timeoutTime - System.currentTimeMillis()) > 0) {
         Message<byte[]> msg = consumer.receive((int) remaining, TimeUnit.MILLISECONDS);
         if (msg == null) {
            break;
         }
         logger.info("Received a new Pulsar Message: " + new String(msg.getValue(), StandardCharsets.UTF_8));

         ConsumedMessage message = new ConsumedMessage();
         message.setReceivedAt(System.currentTimeMillis());
         message.setHeaders(buildHeaders(msg.getProperties()));
         message.setPayload(msg.getValue());
         messages.add(message);
      }

      // Disconnect before returning results.
      close();
      return messages;
   }

   /** Build set of Microcks headers from Pulsar message properties. */
   private Set<Header> buildHeaders(Map<String, String> properties) {
      if (properties == null || properties.isEmpty()) {
         return null;
      }
      Set<Header> results = new HashSet<>();
      for (Map.Entry<String, String> property : properties.entrySet()) {
         Header result = new Header();
         result.setName(property.getKey());
         result.setValues(Set.of(property.getValue()));
         results.add(result);
      }
      return results;
   }

   /**
    * Close the resources used by this task. Namely the Pulsar consumer and client.
    * @throws IOException should not happen.
    */
   @Override
   public void close() throws IOException {
      if (client != null) {
         // Async because a blocking close takes ~2s and would overrun the test timeout. It also closes the consumer.
         client.closeAsync();
      }
   }

   private void initializePulsarConsumer() throws PulsarClientException {
      Matcher matcher = ENDPOINT_PATTERN.matcher(specification.getEndpointUrl().trim());
      // Call matcher.find() to be able to use named expressions.
      matcher.find();
      String endpointBrokerUrl = matcher.group("brokerUrl");
      String endpointTopic = matcher.group("topic");

      ClientBuilder clientBuilder = PulsarClient.builder().serviceUrl("pulsar://" + endpointBrokerUrl);
      if (specification.getSecret() != null && specification.getSecret().getToken() != null) {
         logger.debug("Adding token authentication from secret " + specification.getSecret().getName());
         clientBuilder.authentication(AuthenticationFactory.token(specification.getSecret().getToken()));
      }
      client = clientBuilder.build();

      // Non durable so that no subscription is left on the broker after the test.
      consumer = client.newConsumer().topic(endpointTopic).subscriptionName("microcks-test-" + UUID.randomUUID())
            .subscriptionMode(SubscriptionMode.NonDurable).subscribe();
   }
}
