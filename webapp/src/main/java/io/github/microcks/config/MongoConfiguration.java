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
package io.github.microcks.config;

import io.github.microcks.domain.ServiceState;
import io.github.microcks.repository.ServiceStateRepository;

import com.mongodb.WriteConcern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.data.mapping.context.MappingContext;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.WriteConcernResolver;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.index.IndexResolver;
import org.springframework.data.mongodb.core.index.MongoPersistentEntityIndexResolver;
import org.springframework.data.mongodb.core.mapping.MongoPersistentEntity;
import org.springframework.data.mongodb.core.mapping.MongoPersistentProperty;

/**
 * Configuration object for MongoDB backend.
 * @author laurent
 */
@Configuration
public class MongoConfiguration {

   /** A simple logger for diagnostic messages. */
   private static final Logger log = LoggerFactory.getLogger(MongoConfiguration.class);

   /** How many times to try building ServiceState indices. */
   private static final int MAX_INDEX_ATTEMPTS = 3;

   MongoTemplate mongoTemplate;
   private final ServiceStateRepository serviceStateRepository;

   /**
    * Build a MongoConfiguration with required dependencies.
    * @param mongoTemplate          Template for updating Mongo indexes
    * @param serviceStateRepository Repository used to clean up states before indexing
    */
   MongoConfiguration(MongoTemplate mongoTemplate, ServiceStateRepository serviceStateRepository) {
      this.mongoTemplate = mongoTemplate;
      this.serviceStateRepository = serviceStateRepository;
   }

   @EventListener(ContextRefreshedEvent.class)
   public void initIndicesAfterStartup() {
      // Ensure indices in a background thread: this requires a Mongo roundtrip that doesn't
      // need to block or delay the application startup completion.
      Thread.ofVirtual().name("mongo-indices-initializer").start(() -> {
         log.info("Ensuring indices for ServiceState");
         ensureServiceStateIndices();
      });
   }

   /** Remove duplicated ServiceState (they prevent the unique index creation) and then create indices. */
   void ensureServiceStateIndices() {
      MappingContext<? extends MongoPersistentEntity<?>, MongoPersistentProperty> mappingContext = mongoTemplate
            .getConverter().getMappingContext();

      IndexResolver resolver = new MongoPersistentEntityIndexResolver(mappingContext);
      IndexOperations indexOps = mongoTemplate.indexOps(ServiceState.class);

      for (int attempt = 1; attempt <= MAX_INDEX_ATTEMPTS; attempt++) {
         try {
            long removed = serviceStateRepository.removeDuplicates();
            if (removed > 0) {
               log.warn("Removed {} duplicated ServiceState entries", removed);
            }
            resolver.resolveIndexFor(ServiceState.class).forEach(indexOps::createIndex);
            return;
         } catch (DataAccessException e) {
            // A duplicate may have been written between cleanup and index creation.
            log.warn("Attempt {} to create ServiceState indices failed", attempt, e);
         }
      }
      log.error("Unable to create ServiceState indices");
   }

   @Bean
   public WriteConcernResolver writeConcernResolver() {
      return action -> {
         log.info("Using Write Concern of Acknowledged");
         return WriteConcern.ACKNOWLEDGED;
      };
   }
}
