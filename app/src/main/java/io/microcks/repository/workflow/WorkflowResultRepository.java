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
package io.microcks.repository.workflow;

import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.domain.workflow.WorkflowModel.WorkflowRunStatus;
import io.microcks.repository.ObjectIdRepository;

import com.mongodb.client.model.Filters;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.Updates;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.Date;
import java.util.List;

/**
 * Repository for the runs of workflows.
 * @author SebastienDegodez
 */
@ApplicationScoped
public class WorkflowResultRepository implements ObjectIdRepository<WorkflowResult> {

   private static final int MAX_NUMBERING_ATTEMPTS = 50;

   /**
    * Panache has no declarative index support: create the indexes (idempotent) at startup. A run is numbered once in
    * its document; the runs not numbered, as the ones the tests write, are left out of that index.
    */
   void ensureIndexes(@Observes StartupEvent event) {
      mongoCollection().createIndex(Indexes.ascending("documentId", "number"), new IndexOptions().unique(true)
            .partialFilterExpression(new Document("number", new Document("$type", "number"))));
      mongoCollection().createIndex(Indexes.ascending("documentId"));
   }

   /**
    * Number a run after the last one of its document, and store it. Runs of one document are numbered once each: a run
    * numbered at the same time by another gets the next number, as the unique index of the numbers refuses its own.
    * @param run The run, with its document
    * @return The stored run, numbered
    */
   public WorkflowResult saveNumbered(WorkflowResult run) {
      for (int attempt = 1;; attempt++) {
         WorkflowResult last = findTopByDocumentIdOrderByNumberDesc(run.getDocumentId());
         run.setNumber(last == null || last.getNumber() == null ? 1L : last.getNumber() + 1L);
         try {
            return save(run);
         } catch (RuntimeException re) {
            if (!DuplicateKeys.isDuplicateKey(re) || attempt == MAX_NUMBERING_ATTEMPTS) {
               throw re;
            }
         }
      }
   }

   /**
    * @param cutoff The date before which the last report of a run is too old
    * @return The runs still in progress whose last report is older than the cutoff
    */
   public List<WorkflowResult> findInProgressNotReportedSince(Date cutoff) {
      return list(new Document("status", WorkflowRunStatus.IN_PROGRESS.name()).append("lastReportDate",
            new Document("$lt", cutoff)));
   }

   /**
    * End a run as failed if it is still in progress and has not been reported on since the cutoff, in one atomic
    * update: a report arriving at the same time either comes first, and the run is left alone, or comes after, and is
    * refused.
    * @param runId   The id of the run
    * @param cutoff  The date before which the last report of the run is too old
    * @param message Why the run failed
    * @return The failed run; null when it is not in progress anymore or was reported on since
    */
   public WorkflowResult failIfNotReportedSince(String runId, Date cutoff, String message) {
      Bson stalled = Filters.and(Filters.eq("_id", ObjectIdRepository.toStoredId(runId)),
            Filters.eq("status", WorkflowRunStatus.IN_PROGRESS.name()), Filters.lt("lastReportDate", cutoff));
      return mongoCollection().findOneAndUpdate(stalled,
            Updates.combine(Updates.set("status", WorkflowRunStatus.FAILURE.name()), Updates.set("message", message)),
            new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
   }

   /**
    * Store a run read earlier, only if it is still in progress, in one atomic write: a run the expiry ended in the
    * meantime is left as it is.
    * @param run The run, as it stands
    * @return Whether the run was stored; false when it is not in progress anymore
    */
   public boolean replaceIfInProgress(WorkflowResult run) {
      Bson inProgress = Filters.and(Filters.eq("_id", ObjectIdRepository.toStoredId(run.getId())),
            Filters.eq("status", WorkflowRunStatus.IN_PROGRESS.name()));
      return mongoCollection().replaceOne(inProgress, run).getMatchedCount() > 0;
   }

   /**
    * @param documentId The id of a document
    * @return The run of the workflows of that document with the highest number; null when none ran
    */
   public WorkflowResult findTopByDocumentIdOrderByNumberDesc(String documentId) {
      return find("documentId", Sort.descending("number"), documentId).firstResult();
   }

   /**
    * @param documentId The id of a document
    * @param filter     The filters the runs match
    * @param page       The index of the page of runs to find, newest run first
    * @param size       The size of the page
    * @return The runs of the workflows of that document matching the filters, in that page
    */
   public List<WorkflowResult> findByDocumentIdAndFilter(String documentId, WorkflowRunFilter filter, int page,
         int size) {
      return find(query(documentId, filter), new Document("number", -1)).page(Page.of(page, size)).list();
   }

   /**
    * @param documentId The id of a document
    * @param filter     The filters the runs match
    * @return How many runs of the workflows of that document match the filters
    */
   public long countByDocumentIdAndFilter(String documentId, WorkflowRunFilter filter) {
      return count(query(documentId, filter));
   }

   /** The runs of a document, each filter adding its criterion only when it is given. */
   private static Document query(String documentId, WorkflowRunFilter filter) {
      Document query = new Document("documentId", documentId);
      if (filter.workflowId() != null) {
         query.append("workflowId", filter.workflowId());
      }
      if (filter.target() != null) {
         query.append("target", filter.target().name());
      }
      if (filter.result() != null) {
         query.append("status", filter.result().name());
      }
      return query;
   }
}
