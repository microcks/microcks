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
package io.microcks.testsupport;

import java.time.Duration;
import java.util.function.Predicate;

/**
 * Waits, for a bounded time, for something the application does in the background: a run the minion reports on, the
 * spans a call leaves. The condition is polled until it holds; the wait ends with a clear failure when it never does.
 * @author SebastienDegodez
 */
public final class Eventually {

   private static final Duration POLL_INTERVAL = Duration.ofMillis(50);

   private Eventually() {
   }

   /** Reads the value to poll; it may fail with a checked exception. */
   @FunctionalInterface
   public interface Source<T> {
      T read() throws Exception;
   }

   /**
    * Poll a value until it is the one waited for.
    * @param description What is waited for, for the failure message
    * @param timeout     How long to wait at most
    * @param source      Reads the value
    * @param done        Tells whether the value is the one waited for
    * @param <T>         The type of the value
    * @return The first value that is the one waited for
    * @throws Exception      when reading the value fails
    * @throws AssertionError when no value is the one waited for before the timeout, naming the last one read
    */
   public static <T> T until(String description, Duration timeout, Source<T> source, Predicate<T> done)
         throws Exception {
      long deadline = System.nanoTime() + timeout.toNanos();
      T value = source.read();
      while (!done.test(value)) {
         if (System.nanoTime() >= deadline) {
            throw new AssertionError(
                  "Gave up waiting for " + description + " after " + timeout.toMillis() + " ms; last value: " + value);
         }
         Thread.sleep(POLL_INTERVAL.toMillis());
         value = source.read();
      }
      return value;
   }
}
