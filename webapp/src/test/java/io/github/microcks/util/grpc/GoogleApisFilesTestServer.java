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
package io.github.microcks.util.grpc;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;

/**
 * A minimal local stand-in for <code>https://raw.githubusercontent.com/googleapis/googleapis/...</code>, so that tests
 * resolving remote Protobuf imports do not depend on network access to GitHub. Files are served from the classpath
 * under <code>io/github/microcks/util/grpc/googleapis/</code>; they are copied unchanged from
 * <a href="https://github.com/googleapis/googleapis">googleapis/googleapis</a> at commit
 * <code>37c1b22822d27cfc3fe13f2332128bbc9febfe5d</code> (Apache License 2.0).
 */
class GoogleApisFilesTestServer implements AutoCloseable {

   private static final String RESOURCES_ROOT = "googleapis/";

   private final HttpServer server;

   GoogleApisFilesTestServer() throws IOException {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext("/", this::handle);
      server.start();
   }

   /** @return The URL of a file in the served repository, like its raw.githubusercontent.com URL. */
   String rawFileURL(String path) {
      return "http://localhost:" + server.getAddress().getPort() + "/" + path;
   }

   private void handle(HttpExchange exchange) throws IOException {
      String path = exchange.getRequestURI().getPath().substring(1);
      byte[] body = null;
      if (!path.contains("..")) {
         try (InputStream in = GoogleApisFilesTestServer.class.getResourceAsStream(RESOURCES_ROOT + path)) {
            if (in != null) {
               body = in.readAllBytes();
            }
         }
      }
      if (body == null) {
         exchange.sendResponseHeaders(404, -1);
      } else {
         exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
         exchange.sendResponseHeaders(200, body.length);
         try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
         }
      }
      exchange.close();
   }

   @Override
   public void close() {
      server.stop(0);
   }
}
