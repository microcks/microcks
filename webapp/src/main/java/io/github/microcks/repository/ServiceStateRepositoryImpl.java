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

package io.github.microcks.repository;

import io.github.microcks.domain.ServiceState;

import org.bson.Document;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.Date;
import java.util.List;

/**
 * Implementation of CustomServiceStateRepository.
 * @author laurent
 */
public class ServiceStateRepositoryImpl implements CustomServiceStateRepository {

   private static final int MAX_UPSERT_ATTEMPTS = 3;

   private final MongoTemplate template;

   /**
    * Build a ServiceStateRepositoryImpl with required dependencies.
    * @param template The Mongo template to use
    */
   public ServiceStateRepositoryImpl(MongoTemplate template) {
      this.template = template;
   }

   @Override
   public void upsert(String serviceId, String key, String value, Date expireAt) {
      Query query = new Query(Criteria.where("serviceId").is(serviceId).and("key").is(key));
      Update update = new Update().set("value", value).set("expireAt", expireAt);

      for (int attempt = 1;; attempt++) {
         try {
            template.upsert(query, update, ServiceState.class);
            return;
         } catch (DuplicateKeyException e) {
            // A concurrent upsert inserted this key first: retrying will update it.
            if (attempt >= MAX_UPSERT_ATTEMPTS) {
               throw e;
            }
         }
      }
   }

   @Override
   public long removeDuplicates() {
      Aggregation aggregation = Aggregation.newAggregation(Aggregation.group("serviceId", "key").count().as("count"),
            Aggregation.match(Criteria.where("count").gt(1)));
      List<Document> groups = template.aggregate(aggregation, ServiceState.class, Document.class).getMappedResults();

      long removed = 0;
      for (Document group : groups) {
         Document id = group.get("_id", Document.class);
         Query query = new Query(
               Criteria.where("serviceId").is(id.getString("serviceId")).and("key").is(id.getString("key")))
                     .with(Sort.by(Sort.Direction.DESC, "expireAt"));
         List<ServiceState> states = template.find(query, ServiceState.class);
         for (ServiceState state : states.stream().skip(1).toList()) {
            removed += template.remove(state).getDeletedCount();
         }
      }
      return removed;
   }
}
