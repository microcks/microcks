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
package io.github.microcks.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/**
 * A minimal local stand-in for the GitLab repository files API
 * (<code>/api/v4/projects/{id}/repository/files/{url-encoded path}/raw</code>), so that tests importing from a GitLab
 * URL do not depend on gitlab.com and its unauthenticated rate limits. Files are served from the classpath under
 * <code>io/github/microcks/service/gitlab/</code> with the <code>X-Gitlab-File-Name</code> header GitLab sends. It is a
 * raw socket server because <code>com.sun.net.httpserver</code> rewrites header names to
 * <code>X-gitlab-file-name</code>.
 */
class GitLabFilesTestServer implements AutoCloseable {

   static final String FILES_PATH = "/api/v4/projects/53583367/repository/files/";
   private static final String RESOURCES_ROOT = "gitlab/";

   private final ServerSocket serverSocket;

   GitLabFilesTestServer() throws IOException {
      serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
      Thread acceptor = new Thread(this::serve, "gitlab-files-test-server");
      acceptor.setDaemon(true);
      acceptor.start();
   }

   /** @return The URL of a file in the served repository, like GitLab's raw file URL. */
   String rawFileURL(String encodedPath) {
      return "http://localhost:" + serverSocket.getLocalPort() + FILES_PATH + encodedPath + "/raw?head=main";
   }

   private void serve() {
      while (!serverSocket.isClosed()) {
         try (Socket socket = serverSocket.accept()) {
            handle(socket);
         } catch (IOException ioe) {
            // Socket closed or client went away: nothing to do.
         }
      }
   }

   private void handle(Socket socket) throws IOException {
      BufferedReader reader = new BufferedReader(
            new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
      String requestLine = reader.readLine();
      String line;
      while ((line = reader.readLine()) != null && !line.isEmpty()) {
         // Skip request headers.
      }
      byte[] body = null;
      String fileName = null;
      if (requestLine != null) {
         // GET /api/v4/projects/53583367/repository/files/folder%2Ffile.yaml/raw?head=main HTTP/1.1
         String target = requestLine.split(" ")[1];
         String rawPath = target.contains("?") ? target.substring(0, target.indexOf('?')) : target;
         if (rawPath.startsWith(FILES_PATH) && rawPath.endsWith("/raw")) {
            String filePath = URLDecoder.decode(
                  rawPath.substring(FILES_PATH.length(), rawPath.length() - "/raw".length()), StandardCharsets.UTF_8);
            try (InputStream in = GitLabFilesTestServer.class.getResourceAsStream(RESOURCES_ROOT + filePath)) {
               if (in != null) {
                  body = in.readAllBytes();
                  fileName = filePath.substring(filePath.lastIndexOf('/') + 1);
               }
            }
         }
      }
      OutputStream out = socket.getOutputStream();
      if (body == null) {
         out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
               .getBytes(StandardCharsets.ISO_8859_1));
      } else {
         out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nX-Gitlab-File-Name: " + fileName
               + "\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n")
                     .getBytes(StandardCharsets.ISO_8859_1));
         out.write(body);
      }
      out.flush();
   }

   @Override
   public void close() throws IOException {
      serverSocket.close();
   }
}
