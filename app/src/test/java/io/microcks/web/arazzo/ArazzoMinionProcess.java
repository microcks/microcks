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
package io.microcks.web.arazzo;

import io.microcks.testsupport.Eventually;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * The Arazzo minion, packaged by its module (minions/workflow), run as a separate process for the end-to-end tests of
 * the webapp. Package it first with {@code mvn package -DskipTests -pl minions/workflow -am}.
 * @author SebastienDegodez
 */
public final class ArazzoMinionProcess {

   private static final Path QUARKUS_RUN = Path.of("..", "minions", "workflow", "target", "quarkus-app",
         "quarkus-run.jar");
   private static final Duration STARTUP_TIMEOUT = Duration.ofSeconds(60);

   private final int port;
   private Process process;

   public ArazzoMinionProcess() {
      this.port = freePort();
   }

   public String url() {
      return "http://localhost:" + port;
   }

   public boolean isStarted() {
      return process != null && process.isAlive();
   }

   /**
    * Start the minion, reporting runs to and calling the mocks of the Microcks instance at microcksUrl.
    * @param microcksUrl The base URL of the webapp under test
    */
   public void start(String microcksUrl) throws IOException, InterruptedException {
      if (!Files.exists(QUARKUS_RUN)) {
         throw new IllegalStateException(
               "The Arazzo minion is not packaged: run mvn package -DskipTests -pl minions/workflow -am first");
      }
      String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
      process = new ProcessBuilder(List.of(java, "-Dquarkus.http.port=" + port, "-Dmicrocks.url=" + microcksUrl, "-jar",
            QUARKUS_RUN.toAbsolutePath().toString())).redirectErrorStream(true)
                  .redirectOutput(new File("target/arazzo-minion.log")).start();
      awaitReadiness();
   }

   public void stop() {
      if (process != null) {
         process.destroy();
      }
   }

   private void awaitReadiness() throws InterruptedException {
      HttpClient client = HttpClient.newHttpClient();
      try {
         Eventually.until("the Arazzo minion to be ready, see target/arazzo-minion.log", STARTUP_TIMEOUT, () -> {
            try {
               return client.send(HttpRequest.newBuilder(URI.create(url() + "/q/health/ready")).build(),
                     HttpResponse.BodyHandlers.discarding()).statusCode();
            } catch (IOException notYetListening) {
               return 0; // The minion is still starting.
            }
         }, statusCode -> statusCode == 200);
      } catch (InterruptedException ie) {
         throw ie;
      } catch (Exception e) {
         throw new IllegalStateException("The Arazzo minion did not start, see target/arazzo-minion.log", e);
      }
   }

   private static int freePort() {
      try (ServerSocket socket = new ServerSocket(0)) {
         return socket.getLocalPort();
      } catch (IOException ioe) {
         throw new IllegalStateException(ioe);
      }
   }
}
