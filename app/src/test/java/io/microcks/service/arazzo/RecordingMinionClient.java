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
package io.microcks.service.arazzo;

import io.microcks.test.workflow.WorkflowRunRequest;
import io.microcks.util.ObjectMapperFactory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Stands for the workflow minion over HTTP: keeps the runs it receives, and plays them when told how, or refuses them
 * when told to.
 * @author SebastienDegodez
 */
public class RecordingMinionClient extends ArazzoMinionClient {

   private static final ObjectMapper OBJECT_MAPPER = ObjectMapperFactory.getJsonObjectMapper();
   private static final HttpServer SERVER = startServer();
   private static final List<WorkflowRunRequest> REQUESTS = new CopyOnWriteArrayList<>();
   private static volatile String failureMessage;
   private static volatile Consumer<WorkflowRunRequest> play = request -> {};

   private static HttpServer startServer() {
      try {
         HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
         server.createContext("/api/runs", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            WorkflowRunRequest request = OBJECT_MAPPER.readValue(body, WorkflowRunRequest.class);
            if (failureMessage != null) {
               byte[] message = failureMessage.getBytes(StandardCharsets.UTF_8);
               exchange.sendResponseHeaders(500, message.length);
               try (OutputStream out = exchange.getResponseBody()) {
                  out.write(message);
               }
               return;
            }
            REQUESTS.add(request);
            play.accept(request);
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
         });
         server.start();
         return server;
      } catch (IOException ioe) {
         throw new UncheckedIOException(ioe);
      }
   }

   public String url() {
      return "http://localhost:" + SERVER.getAddress().getPort();
   }

   public RecordingMinionClient() {
      System.setProperty("workflow-minion.url", url());
   }

   @Override
   public void launch(WorkflowRunRequest request) throws ArazzoMinionException {
      if (failureMessage != null) {
         throw new ArazzoMinionException(failureMessage, null);
      }
      REQUESTS.add(request);
      play.accept(request);
   }

   /** Clears runs, play callback and configured refusal. */
   public void reset() {
      REQUESTS.clear();
      failureMessage = null;
      play = request -> {};
      System.setProperty("workflow-minion.url", url());
   }

   /** Every run handed from now on is played this way, reporting its steps and outcome as the minion does. */
   public void plays(Consumer<WorkflowRunRequest> play) {
      RecordingMinionClient.play = play;
   }

   /** The runs handed so far. */
   public List<WorkflowRunRequest> requests() {
      return new ArrayList<>(REQUESTS);
   }

   /** Every run handed from now on is not received, for this reason. */
   public void failWith(ArazzoMinionException failure) {
      failureMessage = failure.getMessage();
   }
}
