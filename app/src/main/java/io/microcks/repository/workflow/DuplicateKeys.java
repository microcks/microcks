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

import com.mongodb.ErrorCategory;
import com.mongodb.MongoBulkWriteException;
import com.mongodb.MongoWriteException;

/**
 * Tells when MongoDB refused a write because a unique index already holds its key.
 * @author SebastienDegodez
 */
public final class DuplicateKeys {

   private DuplicateKeys() {
   }

   /**
    * @param failure What a write threw
    * @return Whether a unique index refused the write, whichever way the driver reports it
    */
   public static boolean isDuplicateKey(Throwable failure) {
      for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
         if (cause instanceof MongoWriteException write
               && write.getError().getCategory() == ErrorCategory.DUPLICATE_KEY) {
            return true;
         }
         if (cause instanceof MongoBulkWriteException bulk
               && bulk.getWriteErrors().stream()
                     .anyMatch(error -> error.getCategory() == ErrorCategory.DUPLICATE_KEY)) {
            return true;
         }
      }
      return false;
   }
}
