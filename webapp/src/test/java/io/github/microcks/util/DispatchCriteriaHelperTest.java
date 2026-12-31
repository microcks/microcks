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
package io.github.microcks.util;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimap;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.NestedTestConfiguration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * This is a test case for DispatchCriteriaHelper class.
 * @author laurent
 */
class DispatchCriteriaHelperTest {

   @Nested
   class ExtractParamsFromURI {
      @Test
      void testExtractParamsFromURI() {
         // Check with parameters.
         String requestPath = "/v2/pet/findByStatus?user_key=998bac0775b1d5f588e0a6ca7c11b852&status=available";

         // Dispatch string params are sorted.
         String dispatchCriteria = DispatchCriteriaHelper.extractParamsFromURI(requestPath);
         assertEquals("user_key && status", dispatchCriteria);
      }

      @Test
      void testBuildAndExtractFromParamsAgree() {
         Multimap<String, String> headers = ArrayListMultimap.create();
         headers.put("tenant", "myTenant");
         headers.put("version", "1.2");
         String result = DispatchCriteriaHelper.buildFromParamsMap("tenant && version", headers);
         assertEquals("?tenant=myTenant?version=1.2", result);

         Map<String, String> headersMap = Map.of("tenant", "myTenant", "version", "1.2");
         result = DispatchCriteriaHelper.extractFromParamMap("tenant && version", headersMap);
         assertEquals("?tenant=myTenant?version=1.2", result);
      }
   }

   @Nested
   class ExtractPartsFromURIs {
      @Test
      void testExtractPartsFromURIs() {
         // Prepare a bunch of uri paths.
         List<String> resourcePaths = new ArrayList<>();
         resourcePaths.add("/v2/pet/findByDate/2017");
         resourcePaths.add("/v2/pet/findByDate/2016/12");
         resourcePaths.add("/v2/pet/findByDate/2016/12/20");

         // Dispatch parts in natural order.
         // Should be deduced to something like "/v2/pet/findByDate/{part1}/{part2}/{part3}"
         String dispatchCriteria = DispatchCriteriaHelper.extractPartsFromURIs(resourcePaths);
         assertEquals("part1 && part2 && part3", dispatchCriteria);

         // 2nd case: variable part is not terminating.
         resourcePaths = new ArrayList<>();
         resourcePaths.add("/v2/pet/1/tattoos");
         resourcePaths.add("/v2/pet/23/tattoos");

         // Should be deduced to something like "/v2/pet/{part1}/tattoos"
         dispatchCriteria = DispatchCriteriaHelper.extractPartsFromURIs(resourcePaths);
         assertEquals("part1", dispatchCriteria);
      }
   }

   @Nested
   class ExtractPartsFromURIPattern {
      @Test
      void testExtractPartsFromURIPattern() {
         // Check with single URI pattern.
         String operationName = "/deployment/byComponent/{component}/{version}?{{param}}";

         String dispatchCriteria = DispatchCriteriaHelper.extractPartsFromURIPattern(operationName);
         assertEquals("component && version", dispatchCriteria);

         // Check with swagger/postman syntax.
         operationName = "/deployment/byComponent/:component/:version?{{param}}";

         dispatchCriteria = DispatchCriteriaHelper.extractPartsFromURIPattern(operationName);
         assertEquals("component && version", dispatchCriteria);

         // Check with extra path containing special character.
         operationName = "/deployment/byComponent/{component}/{version}/$count";

         dispatchCriteria = DispatchCriteriaHelper.extractPartsFromURIPattern(operationName);
         assertEquals("component && version", dispatchCriteria);
      }
   }

   @Nested
   class ExtractFromURIPattern {
      @ParameterizedTest
      @CsvSource({
            // Check with parts sorted in natural order.
            "/deployment/byComponent/myComp/1.2, /deployment/byComponent/{component}/{version}",
            // Check with parts expressed using swagger/postman syntax.
            "/deployment/byComponent/myComp/1.2, /deployment/byComponent/:component/:version",
            // Check with parts expressed using swagger/postman syntax.
            "/deployment/byComponent/myComp/1.2/$count, /deployment/byComponent/:component/:version/$count", })
      void testExtractFromURIPattern(String requestPath, String operationName) {

         final String dispatcherRule = "component && version";
         final String expectedCriteria = "/component=myComp/version=1.2";

         // Dispatch string parts are sorted.
         String dispatchCriteria = DispatchCriteriaHelper.extractFromURIPattern(dispatcherRule, operationName,
               requestPath);
         assertEquals(expectedCriteria, dispatchCriteria);
      }

      @Test
      void testExtractFromURIPattern2() {
         String resourcePath = "/pet/2";
         String operationName = "/pet/:petId";
         String paramRule = "petId";

         String dispatchCriteria = DispatchCriteriaHelper.extractFromURIPattern(paramRule, operationName, resourcePath);
         assertEquals("/petId=2", dispatchCriteria);

         resourcePath = "/order/123456";
         operationName = "/order/:id";
         paramRule = "id";

         dispatchCriteria = DispatchCriteriaHelper.extractFromURIPattern(paramRule, operationName, resourcePath);
         assertEquals("/id=123456", dispatchCriteria);
      }

      @Test
      void testUnsorted() {
         // Check with parts not sorted in natural order.
         String requestPath = "/deployment/byComponent/1.2/myComp";
         String operationName = "/deployment/byComponent/{version}/{component}";
         String paramRule = "version && component";

         // Dispatch string parts are sorted.
         String dispatchCriteria = DispatchCriteriaHelper.extractFromURIPattern(paramRule, operationName, requestPath);
         assertEquals("/component=myComp/version=1.2", dispatchCriteria);


         // Add more tests with different keys that will be not naturally ordered in default Map impl.
         requestPath = "/deployment/byComponent/1.2/myComp";
         operationName = "/deployment/byComponent/{seconda}/{first}";
         paramRule = "first && seconda";

         // Dispatch string parts are sorted.
         dispatchCriteria = DispatchCriteriaHelper.extractFromURIPattern(paramRule, operationName, requestPath);
         assertEquals("/first=myComp/seconda=1.2", dispatchCriteria);
      }

      @Test
      void testWithExtension() {
         // Check with parts sorted in natural order.
         String requestPath = "/deployment/byComponent/myComp/1.2.json";
         String operationName = "/deployment/byComponent/{component}/{version}.json";
         String paramRule = "component && version";

         // Dispatch string parts are sorted.
         String dispatchCriteria = DispatchCriteriaHelper.extractFromURIPattern(paramRule, operationName, requestPath);
         assertEquals("/component=myComp/version=1.2", dispatchCriteria);
      }

      @ParameterizedTest
      @CsvSource({ "component, /component=myComp", "version, /version=1.2",
            "component && version, /component=myComp/version=1.2", "component ?? apiKey, /component=myComp" })
      void testWithCustomRule(String paramRule, String expectedCriteria) {
         // Check with parts sorted in natural order.
         String requestPath = "/deployment/byComponent/myComp/1.2";
         String operationName = "/deployment/byComponent/{component}/{version}";

         // Dispatch string parts are sorted.
         String dispatchCriteria = DispatchCriteriaHelper.extractFromURIPattern(paramRule, operationName, requestPath);
         assertEquals(expectedCriteria, dispatchCriteria);
      }
   }

   @Nested
   class ExtractMapFromURIPattern {
      @Test
      void extractedMapIsFilteredByParamsRuleString() {
         String paramsRuleString = "param1 && param3";
         String requestPath = "/deployment/byComponent/first/second/third";
         String operationName = "/deployment/byComponent/{param1}/{param2}/{param3}";

         var extractedMap = DispatchCriteriaHelper.extractMapFromURIPattern(paramsRuleString, operationName,
               requestPath);
         assertTrue(extractedMap.keySet().containsAll(Set.of("param1", "param3")));
         assertFalse(extractedMap.containsKey("param2"));
         assertEquals("first", extractedMap.get("param1"));
         assertEquals("third", extractedMap.get("param3"));
      }

      @ParameterizedTest
      @CsvSource({
            // Check with parts sorted in natural order.
            "/deployment/byComponent/myComp/1.2, /deployment/byComponent/{component}/{version}",
            // Check with parts expressed using swagger/postman syntax.
            "/deployment/byComponent/myComp/1.2, /deployment/byComponent/:component/:version",
            // Check with parts expressed using swagger/postman syntax.
            "/deployment/byComponent/myComp/1.2/$count, /deployment/byComponent/:component/:version/$count", })
      void extractedMapContainsAllParamsWithCorrectValues(String requestPath, String operationName) {
         var extractedMap = DispatchCriteriaHelper.extractMapFromURIPattern(operationName, requestPath);
         assertTrue(extractedMap.keySet().containsAll(Set.of("version", "component")));
         assertEquals("myComp", extractedMap.get("component"));
         assertEquals("1.2", extractedMap.get("version"));
      }

      @ParameterizedTest
      @CsvSource({ "/pet/2, /pet/:petId, petId, 2", "/order/123456, /order/:id, id, 123456", })
      void extractedMapContainsCorrectParamValue(String requestPath, String operationName, String expectedParameter,
            String expectedValue) {
         var extractedMap = DispatchCriteriaHelper.extractMapFromURIPattern(operationName, requestPath);
         assertTrue(extractedMap.containsKey(expectedParameter));
         assertEquals(expectedValue, extractedMap.get(expectedParameter));
      }

      @Test
      void extractedMapContainsParamWithExtension() {
         String requestPath = "/deployment/byComponent/myComp/1.2.json";
         String operationName = "/deployment/byComponent/{component}/{version}.json";

         var extractedMap = DispatchCriteriaHelper.extractMapFromURIPattern(operationName, requestPath);
         assertTrue(extractedMap.keySet().containsAll(Set.of("version", "component")));
         assertEquals("myComp", extractedMap.get("component"));
         assertEquals("1.2", extractedMap.get("version"));
      }
   }

   @Nested
   class ExtractFromURIParams {
      @Test
      void testExtractFromURIParams() {
         // Check with parameters in no particular order.
         String requestPath = "/v2/pet/findByDate/2017/01/04?user_key=998bac0775b1d5f588e0a6ca7c11b852&status=available";

         // Only 1 parameter should be taken into account according to rules.
         String dispatchCriteria = DispatchCriteriaHelper.extractFromURIParams("user_key", requestPath);
         assertEquals("?user_key=998bac0775b1d5f588e0a6ca7c11b852", dispatchCriteria);

         // 2 parameters should be considered and sorted according to rules.
         dispatchCriteria = DispatchCriteriaHelper.extractFromURIParams("user_key && status", requestPath);
         assertEquals("?status=available?user_key=998bac0775b1d5f588e0a6ca7c11b852", dispatchCriteria);
      }

      @Test
      void testExtractFromURIParamsWithEmpty() {
         // Check with parameters that allows empty.
         String requestPath = "/search?param1=test&param2=&param3=";

         // Only 1 parameter should be taken into account according to rules.
         String dispatchCriteria = DispatchCriteriaHelper.extractFromURIParams("param1 && param2", requestPath);
         assertEquals("?param1=test", dispatchCriteria);
      }

      @Test
      void testExtractFromURIParamsIgnoresPartialNames() {
         assertEquals("?page_size=10",
               DispatchCriteriaHelper.extractFromURIParams("page_size", "/items?page_size=10&page=2"));
      }
   }

   @Nested
   class BuildFromPartsMap {
      @Test
      void testBuildFromPartsMap() {
         Multimap<String, String> partsMap = ArrayListMultimap.create();
         partsMap.put("year", "2018");
         partsMap.put("month", "05");
         partsMap.put("year-summary", "true");
         partsMap.put("half-year", "true");

         // Dispatch string parts are sorted.
         String dispatchCriteria = DispatchCriteriaHelper.buildFromPartsMap("month && year", partsMap);
         assertEquals("/month=05/year=2018", dispatchCriteria);

         // Only 1 parameter should be taken into account according to rules.
         dispatchCriteria = DispatchCriteriaHelper.buildFromPartsMap("year", partsMap);
         assertEquals("/year=2018", dispatchCriteria);

         // 2 parameters should be taken into account according to rules with no inclusion of year.
         dispatchCriteria = DispatchCriteriaHelper.buildFromPartsMap("month && year-summary", partsMap);
         assertEquals("/month=05/year-summary=true", dispatchCriteria);
      }
   }

   @Nested
   class BuildFromParamsMap {
      @Test
      void testBuildFromParamsMap() {
         Multimap<String, String> paramsMap = ArrayListMultimap.create();
         paramsMap.put("page", "1");
         paramsMap.put("limit", "20");
         paramsMap.put("limitation", "20");
         paramsMap.put("status", "available");

         // Only 1 parameter should be taken into account according to rules.
         String dispatchCriteria = DispatchCriteriaHelper.buildFromParamsMap("page", paramsMap);
         assertEquals("?page=1", dispatchCriteria);

         // 2 parameters should be considered and sorted according to rules.
         dispatchCriteria = DispatchCriteriaHelper.buildFromParamsMap("page && limit", paramsMap);
         assertEquals("?limit=20?page=1", dispatchCriteria);

         // 2 parameters should be considered and sorted according to rules with no inclusion of limit.
         dispatchCriteria = DispatchCriteriaHelper.buildFromParamsMap("page && limitation", paramsMap);
         assertEquals("?limitation=20?page=1", dispatchCriteria);
      }

      @Test
      void testBuildFromParamsArrayMap() {
         Multimap<String, String> paramsMap = ArrayListMultimap.create();
         paramsMap.put("page", "1");
         paramsMap.put("limit", "20");
         paramsMap.put("limitation", "20");
         paramsMap.put("status", "available");
         paramsMap.put("status", "busy");

         // 2 parameters should be taken into account, one with two values according to rules.
         String dispatchCriteria = DispatchCriteriaHelper.buildFromParamsMap("page && status", paramsMap);
         assertEquals("?page=1?status=available?status=busy", dispatchCriteria);

         // 1 parameter with two values should be taken into account according to rules
         dispatchCriteria = DispatchCriteriaHelper.buildFromParamsMap("status", paramsMap);
         assertEquals("?status=available?status=busy", dispatchCriteria);
      }
   }

   @Nested
   class ExtractCommonSuffix {
      @Test
      void extractCommonSuffix() {
         final var uris = List.of("/ab/def", "/cde/def");
         final var result = DispatchCriteriaHelper.extractCommonSuffix(uris);
         assertEquals("/def", result);
      }
   }

   @Nested
   class ExtractFromParamsMap {
      @Test
      void extractFromParamsMap() {
         Map<String, String> paramsMap = Map.of("foo", "fooValue", "bar", "barValue");

         // Only 1 parameter should be taken into account according to rules.
         String dispatchCriteria = DispatchCriteriaHelper.extractFromParamMap("?foo", paramsMap);
         assertEquals("?foo=fooValue", dispatchCriteria);
      }
   }

   @Nested
   class BuildFromHeadersMap {
      @Test
      void testBuildFromHeadersMap() {
         Multimap<String, String> headersMap = ArrayListMultimap.create();
         headersMap.put("x-tenant", "acme");
         headersMap.put("X-VERSION", "2");
         headersMap.put("Accept", "*/*");

         // Only 1 header should be taken into account according to rules, using the rule casing.
         String dispatchCriteria = DispatchCriteriaHelper.buildFromHeadersMap("X-Tenant", headersMap);
         assertEquals("?X-Tenant=acme", dispatchCriteria);

         // 2 headers should be considered and sorted according to rules, using the rule casing.
         dispatchCriteria = DispatchCriteriaHelper.buildFromHeadersMap("X-Version && X-Tenant", headersMap);
         assertEquals("?X-Tenant=acme?X-Version=2", dispatchCriteria);

         // Headers already using the rule casing should produce the same criteria as before.
         dispatchCriteria = DispatchCriteriaHelper.buildFromHeadersMap("x-tenant", headersMap);
         assertEquals(DispatchCriteriaHelper.buildFromParamsMap("x-tenant", headersMap), dispatchCriteria);
      }

      @Test
      void testBuildFromHeadersMapWithEmpty() {
         // Check with no headers.
         assertEquals("", DispatchCriteriaHelper.buildFromHeadersMap("X-Tenant", null));
         assertEquals("", DispatchCriteriaHelper.buildFromHeadersMap("X-Tenant", ArrayListMultimap.create()));
      }
   }

   @Nested
   class ExtractFromHeadersMap {
      @Test
      void testExtractFromHeadersMap() {
         Map<String, String> headersMap = Map.of("TENANT", "acme", "Version", "2", "Accept", "*/*", "Accept-Language",
               "fr");

         // 2 headers should be considered and sorted according to rules, using the rule casing.
         String dispatchCriteria = DispatchCriteriaHelper.extractFromHeaderMap("tenant && version", headersMap);
         assertEquals("?tenant=acme?version=2", dispatchCriteria);

         // Only 1 header should be taken into account according to rules with no inclusion of accept.
         dispatchCriteria = DispatchCriteriaHelper.extractFromHeaderMap("accept-language", headersMap);
         assertEquals("?accept-language=fr", dispatchCriteria);
      }

      @Test
      void testExtractFromHeadersMapWithEmpty() {
         // Check with no headers.
         assertEquals("", DispatchCriteriaHelper.extractFromHeaderMap("tenant", null));
         assertEquals("", DispatchCriteriaHelper.extractFromHeaderMap("tenant", Map.of()));
      }
   }

   @Nested
   class ImportVsRuntimeConsistency {

      @Test
      void twoHeaderRuleMatchesBetweenImportAndRuntime() {
         Multimap<String, String> importHeaders = ArrayListMultimap.create();
         importHeaders.put("tenant", "acme");
         importHeaders.put("version", "2");
         String storedAtImport = DispatchCriteriaHelper.buildFromParamsMap("tenant && version", importHeaders);

         Map<String, String> runtimeHeaders = new HashMap<>();
         runtimeHeaders.put("tenant", "acme");
         runtimeHeaders.put("version", "2");
         String computedAtRuntime = DispatchCriteriaHelper.extractFromParamMap("tenant && version", runtimeHeaders);

         // Import-time (buildFromParamsMap) and runtime (extractFromParamMap) must produce the same key.
         assertEquals(storedAtImport, computedAtRuntime);
      }

      @Test
      void unrelatedSubstringHeaderIsNotPulledIntoCriteria() {
         Multimap<String, String> importHeaders = ArrayListMultimap.create();
         importHeaders.put("accept-language", "fr");
         String storedAtImport = DispatchCriteriaHelper.buildFromParamsMap("accept-language", importHeaders);

         Map<String, String> runtimeHeaders = new HashMap<>();
         runtimeHeaders.put("accept-language", "fr");
         runtimeHeaders.put("accept", "*/*"); // sent by every real HTTP client
         String computedAtRuntime = DispatchCriteriaHelper.extractFromParamMap("accept-language", runtimeHeaders);

         assertEquals(storedAtImport, computedAtRuntime);
      }

      @Test
      void differentlyCasedHeaderMatchesBetweenImportAndRuntime() {
         Multimap<String, String> importHeaders = ArrayListMultimap.create();
         importHeaders.put("X-Region", "eu");
         String storedAtImport = DispatchCriteriaHelper.buildFromHeadersMap("X-Region", importHeaders);

         Map<String, String> runtimeHeaders = new HashMap<>();
         runtimeHeaders.put("x-region", "eu"); // HTTP/2 clients always send lowercase header names
         runtimeHeaders.put("accept", "*/*");
         String computedAtRuntime = DispatchCriteriaHelper.extractFromHeaderMap("X-Region", runtimeHeaders);

         assertEquals(storedAtImport, computedAtRuntime);
      }
   }
}
