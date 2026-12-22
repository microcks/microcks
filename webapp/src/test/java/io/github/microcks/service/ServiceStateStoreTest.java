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

import io.github.microcks.domain.ServiceState;
import io.github.microcks.repository.RepositoryTestsConfiguration;
import io.github.microcks.repository.ServiceStateRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.MongoPersistentEntityIndexResolver;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test case for ServiceStateStore class.
 * @author laurent
 */
@SpringJUnitConfig(classes = RepositoryTestsConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@TestPropertySource(locations = { "classpath:/config/test.properties" })
class ServiceStateStoreTest {

   private static final String SERVICE_ID = "serviceId";

   @Autowired
   ServiceStateRepository repository;

   @Autowired
   MongoTemplate template;

   ServiceStateStore store;

   @BeforeEach
   public void setUp() {
      store = new ServiceStateStore(repository, SERVICE_ID);
   }

   @Test
   void testServiceStateStore() {
      // Test empty repo.
      String value = store.get("foo");
      assertNull(value);

      // Put one value with default TTL and check.
      store.put("foo", "bar");
      ServiceState state = repository.findByServiceIdAndKey(SERVICE_ID, "foo");
      assertEquals("foo", state.getKey());
      assertEquals("bar", state.getValue());
      assertEquals(SERVICE_ID, state.getServiceId());

      Calendar in9sec = Calendar.getInstance();
      in9sec.add(Calendar.SECOND, 9);
      Calendar in11sec = Calendar.getInstance();
      in11sec.add(Calendar.SECOND, 11);
      assertTrue(state.getExpireAt().after(in9sec.getTime()));
      assertTrue(state.getExpireAt().before(in11sec.getTime()));

      // Test retrieve existing key.
      value = store.get("foo");
      assertEquals("bar", value);

      // Update value with non default TTL and check.
      store.put("foo", "baz", 3600);
      state = repository.findByServiceIdAndKey(SERVICE_ID, "foo");
      assertEquals("foo", state.getKey());
      assertEquals("baz", state.getValue());
      assertEquals(SERVICE_ID, state.getServiceId());

      Calendar inL1h = Calendar.getInstance();
      inL1h.add(Calendar.SECOND, 3500);
      Calendar inG1h = Calendar.getInstance();
      inG1h.add(Calendar.SECOND, 3700);
      assertTrue(state.getExpireAt().after(inL1h.getTime()));
      assertTrue(state.getExpireAt().before(inG1h.getTime()));

      // Remove key.
      store.delete("foo");
      state = repository.findByServiceIdAndKey(SERVICE_ID, "foo");
      assertNull(state);
   }

   @Test
   void testConcurrentFirstWritesKeepOneEntry() throws Exception {
      createIndices();

      try (ExecutorService executor = Executors.newFixedThreadPool(20)) {
         for (int n = 0; n < 50; n++) {
            String key = "key" + n;
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> writes = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
               writes.add(executor.submit(() -> {
                  start.await();
                  store.put(key, "value");
                  return null;
               }));
            }
            start.countDown();
            for (Future<?> write : writes) {
               write.get();
            }
            assertEquals("value", store.get(key));
         }
      }
      assertEquals(50, repository.count());
   }

   @Test
   void testExistingDuplicatesAreRemovedBeforeIndexing() {
      saveState("foo", "old", 60_000);
      saveState("foo", "new", 120_000);
      saveState("other", "kept", 60_000);

      assertEquals(1, repository.removeDuplicates());
      createIndices();

      assertEquals("new", store.get("foo"));
      assertEquals("kept", store.get("other"));
      assertThrows(DuplicateKeyException.class, () -> saveState("foo", "again", 60_000));
   }

   @Test
   void testDuplicatesDoNotBreakGetAndDelete() {
      saveState("foo", "old", 60_000);
      saveState("foo", "new", 120_000);

      assertEquals("new", store.get("foo"));
      store.delete("foo");
      assertNull(store.get("foo"));
      assertEquals(0, repository.count());
   }

   private void saveState(String key, String value, long ttlMillis) {
      ServiceState state = new ServiceState(SERVICE_ID, key);
      state.setValue(value);
      state.setExpireAt(new Date(System.currentTimeMillis() + ttlMillis));
      repository.save(state);
   }

   private void createIndices() {
      new MongoPersistentEntityIndexResolver(template.getConverter().getMappingContext())
            .resolveIndexFor(ServiceState.class).forEach(template.indexOps(ServiceState.class)::createIndex);
   }

   @Test
   void testCustomDefaultTtl() {
      // Arrange
      int customTtl = 60;
      ServiceStateStore customStore = new ServiceStateStore(repository, SERVICE_ID, customTtl);

      // Act
      customStore.put("my-key", "my-value");

      // Assert
      ServiceState state = repository.findByServiceIdAndKey(SERVICE_ID, "my-key");
      assertNotNull(state);
      assertEquals("my-value", state.getValue());

      // Verify expiration is set correctly
      long expectedExpiration = System.currentTimeMillis() + (customTtl * 1000L);
      long diff = Math.abs(expectedExpiration - state.getExpireAt().getTime());

      // Allow 1 second variance for processing execution time
      assertTrue(diff < 1000, "TTL Expiration should be within bounds");
   }
}
