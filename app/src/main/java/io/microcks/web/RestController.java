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
package io.microcks.web;

import io.microcks.domain.Operation;
import io.microcks.domain.ParameterConstraint;
import io.microcks.domain.Resource;
import io.microcks.domain.ResourceType;
import io.microcks.domain.Service;
import io.microcks.repository.ResourceRepository;
import io.microcks.repository.ServiceRepository;
import io.microcks.service.arazzo.ArazzoSessionFailures;
import io.microcks.web.workflow.WorkflowSessionRecorder;
import io.microcks.util.OperationPathPattern;
import io.microcks.util.ParameterConstraintUtil;
import io.microcks.util.SafeLogger;
import io.microcks.util.delay.DelaySpec;
import io.microcks.util.http.HttpHeaders;
import io.microcks.artifact.openapi.OpenAPISchemaValidator;
import io.microcks.artifact.openapi.OpenAPITestRunner;
import io.microcks.artifact.openapi.SwaggerSchemaValidator;
import io.microcks.util.tracing.CommonAttributes;
import io.microcks.util.tracing.CommonEvents;
import io.microcks.util.tracing.TraceUtil;

import com.fasterxml.jackson.databind.JsonNode;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.smallrye.common.annotation.RunOnVirtualThread;
import io.vertx.core.http.HttpServerRequest;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HEAD;
import jakarta.ws.rs.OPTIONS;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * A resource for mocking Rest responses. It serves the very same URLs as the 1.x controller: {@code /rest/{service}/
 * {version}/**} and {@code /rest-valid/{service}/{version}/**} (the latter validating the request body against the
 * OpenAPI/Swagger schema) for all HTTP verbs.
 * @author laurent
 */
@ApplicationScoped
@Path("/")
@RunOnVirtualThread
public class RestController {

   /** A safe logger for filtering user-controlled data in diagnostic messages. */
   private static final SafeLogger log = SafeLogger.getLogger(RestController.class);

   /** Matches the service and version segments followed by an optional (possibly empty) trailing path. */
   private static final String REST_PATH = "/rest/{service}/{version}{path:(/.*)?}";
   private static final String REST_VALID_PATH = "/rest-valid/{service}/{version}{path:(/.*)?}";

   private final ServiceRepository serviceRepository;
   private final ResourceRepository resourceRepository;
   private final RestInvocationProcessor invocationProcessor;
   private final WorkflowSessionRecorder workflowSessionRecorder;
   private final ArazzoSessionFailures arazzoSessionFailures;

   @ConfigProperty(name = "mocks.rest.enable-cors-policy", defaultValue = "true")
   boolean enableCorsPolicy;
   @ConfigProperty(name = "mocks.rest.cors.allowedOrigins", defaultValue = "*")
   String corsAllowedOrigins;
   @ConfigProperty(name = "mocks.rest.cors.allowCredentials", defaultValue = "false")
   boolean corsAllowCredentials;

   @ConfigProperty(name = "validation.resourceUrl", defaultValue = "http://localhost:8080/api/resources/")
   String validationResourceUrl;

   /** The request parameters and context common to all mock endpoints. */
   public static class MockParams {
      @PathParam("service")
      String service;
      @PathParam("version")
      String version;
      @QueryParam("delay")
      Long delay;
      @QueryParam("delayStrategy")
      String delayStrategy;
      @Context
      UriInfo uriInfo;
      @Context
      jakarta.ws.rs.core.HttpHeaders headers;
      @Context
      HttpServerRequest request;
   }

   /**
    * Build a RestController with required dependencies.
    * @param serviceRepository       The repository to access services definitions
    * @param resourceRepository      The repository to access resources definitions
    * @param invocationProcessor     The invocation processor to apply REST mocks dispatching logic
    * @param workflowSessionRecorder The recorder of the invocations naming a verification session
    * @param arazzoSessionFailures   The failures the verification sessions inject in the mocks
    */
   @Inject
   public RestController(ServiceRepository serviceRepository, ResourceRepository resourceRepository,
         RestInvocationProcessor invocationProcessor, WorkflowSessionRecorder workflowSessionRecorder,
         ArazzoSessionFailures arazzoSessionFailures) {
      this.serviceRepository = serviceRepository;
      this.resourceRepository = resourceRepository;
      this.invocationProcessor = invocationProcessor;
      this.workflowSessionRecorder = workflowSessionRecorder;
      this.arazzoSessionFailures = arazzoSessionFailures;
   }

   @GET
   @Path(REST_PATH)
   public Response get(@BeanParam MockParams p, byte[] body) {
      return doExecute("GET", p, body, false);
   }

   @POST
   @Path(REST_PATH)
   public Response post(@BeanParam MockParams p, byte[] body) {
      return doExecute("POST", p, body, false);
   }

   @PUT
   @Path(REST_PATH)
   public Response put(@BeanParam MockParams p, byte[] body) {
      return doExecute("PUT", p, body, false);
   }

   @PATCH
   @Path(REST_PATH)
   public Response patch(@BeanParam MockParams p, byte[] body) {
      return doExecute("PATCH", p, body, false);
   }

   @DELETE
   @Path(REST_PATH)
   public Response delete(@BeanParam MockParams p, byte[] body) {
      return doExecute("DELETE", p, body, false);
   }

   @HEAD
   @Path(REST_PATH)
   public Response head(@BeanParam MockParams p, byte[] body) {
      return doExecute("HEAD", p, body, false);
   }

   @OPTIONS
   @Path(REST_PATH)
   public Response options(@BeanParam MockParams p, byte[] body) {
      return doExecute("OPTIONS", p, body, false);
   }

   @GET
   @Path(REST_VALID_PATH)
   public Response validateGet(@BeanParam MockParams p, byte[] body) {
      return doExecute("GET", p, body, true);
   }

   @POST
   @Path(REST_VALID_PATH)
   public Response validatePost(@BeanParam MockParams p, byte[] body) {
      return doExecute("POST", p, body, true);
   }

   @PUT
   @Path(REST_VALID_PATH)
   public Response validatePut(@BeanParam MockParams p, byte[] body) {
      return doExecute("PUT", p, body, true);
   }

   @PATCH
   @Path(REST_VALID_PATH)
   public Response validatePatch(@BeanParam MockParams p, byte[] body) {
      return doExecute("PATCH", p, body, true);
   }

   @DELETE
   @Path(REST_VALID_PATH)
   public Response validateDelete(@BeanParam MockParams p, byte[] body) {
      return doExecute("DELETE", p, body, true);
   }

   @HEAD
   @Path(REST_VALID_PATH)
   public Response validateHead(@BeanParam MockParams p, byte[] body) {
      return doExecute("HEAD", p, body, true);
   }

   @OPTIONS
   @Path(REST_VALID_PATH)
   public Response validateOptions(@BeanParam MockParams p, byte[] body) {
      return doExecute("OPTIONS", p, body, true);
   }

   /** Common execution logic for both execute and validateAndExecute endpoints. */
   private Response doExecute(String method, MockParams params, byte[] rawBody, boolean validateRequest) {
      String serviceName = params.service;
      String version = params.version;
      ContainerHttpServletRequest request = ContainerHttpServletRequest.from(method, params.uriInfo, params.headers,
            params.request);
      HttpHeaders headers = new HttpHeaders();
      headers.putAll(params.headers.getRequestHeaders());
      String body = decodeBody(rawBody, request.getContentType());

      log.info("Servicing mock response for service [{}, {}] on uri {} with verb {}", serviceName, version,
            request.getRequestURI(), method);
      log.debug("Request body: {}", body);

      long startTime = System.currentTimeMillis();

      // Add an event for the invocation reception with a human-friendly message.
      Span span = Span.current();
      TraceUtil.enableExplainTracing();
      // Tell Live Traces when the invocation comes from a workflow.
      Attributes workflow = MockControllerCommons.getWorkflowAttributes(request);
      span.setAllAttributes(workflow);

      span.addEvent(CommonEvents.INVOCATION_RECEIVED.getEventName(), TraceUtil
            .explainSpanEventBuilder(String.format("Received REST invocation %s %s", method, request.getRequestURI()))
            .put(CommonAttributes.HTTP_METHOD, request.getMethod())
            .put(CommonAttributes.QUERY_STRING, request.getQueryString() != null ? request.getQueryString() : "empty")
            .put(CommonAttributes.BODY_SIZE, body != null ? body.length() : 0)
            .put(CommonAttributes.BODY_CONTENT,
                  body != null ? (body.length() > 1000 ? body.substring(0, 1000) + "..." : body) : "empty")
            .put(CommonAttributes.URI_FULL,
                  request.getRequestURL().toString()
                        + (request.getQueryString() != null ? "?" + request.getQueryString() : ""))
            .put(CommonAttributes.CLIENT_ADDRESS, request.getRemoteAddr() != null ? request.getRemoteAddr() : "")
            .putAll(workflow).build());

      // Find matching service and operation.
      MockInvocationContext ic = findInvocationContext(serviceName, version, request, method);
      if (ic.service() == null) {
         String msg = String.format("The service %s with version %s does not exist!", serviceName, version);
         span.addEvent(CommonEvents.SERVICE_NOT_FOUND.getEventName(), TraceUtil.explainSpanEventBuilder(msg).build());
         span.setStatus(StatusCode.ERROR, msg);
         return Response.status(404).entity(msg.getBytes(StandardCharsets.UTF_8)).build();
      }
      // Found a valid service, add its name and version as span attributes.
      span.setAttribute(CommonAttributes.SERVICE_NAME, ic.service().getName());
      span.setAttribute(CommonAttributes.SERVICE_VERSION, ic.service().getVersion());

      // Check matching operation.
      if (ic.operation() == null) {
         // Handle OPTIONS request if CORS policy is enabled.
         if (enableCorsPolicy && "OPTIONS".equals(method)) {
            log.debug("No valid operation found but Microcks configured to apply CORS policy");
            return handleCorsRequest(request);
         }

         log.debug("No valid operation found and Microcks configured to not apply CORS policy...");
         String msg = String.format("No valid operation found for %s %s on service %s/%s", method, ic.resourcePath(),
               serviceName, version);
         span.addEvent(CommonEvents.OPERATION_NOT_FOUND.getEventName(), TraceUtil.explainSpanEventBuilder(msg).build());
         span.setStatus(StatusCode.ERROR, msg);
         return Response.status(404).build();
      }
      log.debug("Found a valid operation {} with rules: {}", ic.operation().getName(),
            ic.operation().getDispatcherRules());
      span.setAttribute(CommonAttributes.OPERATION_NAME, ic.operation().getName());
      span.setAttribute(CommonAttributes.OPERATION_METHOD, ic.operation().getMethod());

      // Try to validate request payload (body) if validation is enabled.
      if (validateRequest) {
         Response validationError = validateRequestBody(serviceName, version, body, request, ic);
         if (validationError != null) {
            return validationError;
         }
      }

      DelaySpec delay = MockControllerCommons.getDelay(headers, params.delay, params.delayStrategy);
      return processMockInvocationRequest(ic, startTime, delay, body, headers, request);
   }

   /** Decode the request body honoring the charset of the content type (UTF-8 by default). Empty means null. */
   private String decodeBody(byte[] rawBody, String contentType) {
      if (rawBody == null || rawBody.length == 0) {
         return null;
      }
      Charset charset = StandardCharsets.UTF_8;
      if (contentType != null && !contentType.isBlank()) {
         try {
            String charsetName = MediaType.valueOf(contentType).getParameters().get("charset");
            if (charsetName != null) {
               charset = Charset.forName(charsetName);
            }
         } catch (IllegalArgumentException e) {
            log.debug("Unable to read charset of content type, defaulting to UTF-8");
         }
      }
      return new String(rawBody, charset);
   }

   /**
    * Validate request body against OpenAPI/Swagger schema. Returns error response if validation fails, null otherwise.
    */
   private Response validateRequestBody(String serviceName, String version, String body,
         ContainerHttpServletRequest request, MockInvocationContext ic) {

      String shortContentType = getShortContentType(request.getContentType());
      if (body != null && !body.trim().isEmpty() && shortContentType != null
            && OpenAPITestRunner.APPLICATION_JSON_TYPES_PATTERN.matcher(shortContentType).matches()) {
         log.debug("Looking for an OpenAPI/Swagger schema to validate request body");

         Resource openapiSpecResource = findResourceCandidate(ic.service());
         if (openapiSpecResource == null) {
            String msg = String.format("The service %s with version %s does not have an OpenAPI/Swagger schema!",
                  serviceName, version);
            Span span = Span.current();
            TraceUtil.enableExplainTracing();
            span.addEvent(CommonEvents.SCHEMA_NOT_FOUND.getEventName(), TraceUtil.explainSpanEventBuilder(msg).build());
            span.setStatus(StatusCode.ERROR, msg);
            return Response.status(412).entity(msg.getBytes(StandardCharsets.UTF_8)).build();
         }

         List<String> errors = getErrors(body, ic, shortContentType, openapiSpecResource);

         log.debug("Schema validation errors: {}", errors.size());
         // Return a 400 http code with errors.
         if (!errors.isEmpty()) {
            String msg = String.format("Request body validation failed with %d error(s): %s", errors.size(), errors);
            Span span = Span.current();
            TraceUtil.enableExplainTracing();
            span.addEvent(CommonEvents.VALIDATION_FAILED.getEventName(),
                  TraceUtil.explainSpanEventBuilder(msg).build());
            span.setStatus(StatusCode.ERROR, msg);
            return Response.status(400).entity(errors.toString().getBytes(StandardCharsets.UTF_8)).build();
         }
      }
      return null;
   }

   /** Get the errors from OpenAPI/Swagger schema validation. */
   private List<String> getErrors(String body, MockInvocationContext ic, String shortContentType,
         Resource openapiSpecResource) {
      boolean isOpenAPIv3 = !ResourceType.SWAGGER.equals(openapiSpecResource.getType());

      JsonNode openApiSpec = null;
      try {
         openApiSpec = OpenAPISchemaValidator.getJsonNodeForSchema(openapiSpecResource.getContent());
      } catch (IOException ioe) {
         log.debug("OpenAPI specification cannot be transformed into valid JsonNode schema, so failing");
      }

      // Extract JsonNode corresponding to operation.
      String verb = ic.operation().getName().split(" ")[0].toLowerCase();
      String path = ic.operation().getName().split(" ")[1].trim();

      // Get body content as a string.
      JsonNode contentNode = null;
      try {
         contentNode = OpenAPISchemaValidator.getJsonNode(body);
      } catch (IOException ioe) {
         log.debug("Response body cannot be accessed or transformed as Json, returning failure");
      }
      String jsonPointer = "/paths/" + path.replace("/", "~1") + "/" + verb + "/requestBody";

      List<String> errors = null;
      if (isOpenAPIv3) {
         errors = OpenAPISchemaValidator.validateJsonMessage(openApiSpec, contentNode, jsonPointer, shortContentType,
               validationResourceUrl);
      } else {
         errors = SwaggerSchemaValidator.validateJsonMessage(openApiSpec, contentNode, jsonPointer,
               validationResourceUrl);
      }
      return errors;
   }

   /** Process REST mock invocation. */
   private Response processMockInvocationRequest(MockInvocationContext ic, long startTime, DelaySpec delay, String body,
         HttpHeaders headers, ContainerHttpServletRequest request) {

      Span span = Span.current();

      String violationMsg = validateParameterConstraintsIfAny(ic.operation(), request);
      if (violationMsg != null) {
         // if a constraint is violated, add an event and return a 400 error.
         span.addEvent(CommonEvents.PARAMETER_CONSTRAINT_VIOLATED.getEventName(),
               TraceUtil.explainSpanEventBuilder(violationMsg).build());
         span.setStatus(StatusCode.ERROR, "Parameter constraint violation");
         span.setAttribute(CommonAttributes.ERROR_STATUS, 400);

         return Response.status(400).entity((violationMsg + ". Check parameter constraints.").getBytes()).build();
      }

      // In the verification session the invocation names, a step set to fail answers with its chosen example.
      ResponseResult result = arazzoSessionFailures
            .injectedFailure(MockControllerCommons.getWorkflowSessionId(request).orElse(null), ic.service(),
                  ic.operation())
            .map(example -> invocationProcessor.processInjectedFailure(ic, startTime, delay, body, request, example))
            .orElseGet(() -> invocationProcessor.processInvocation(ic, startTime, delay, body,
                  headers.asMultiValueMap(), request));
      // Record the invocation in the verification session it names, if any.
      workflowSessionRecorder.recordRest(ic, request, body, result);
      return toResponse(result);
   }

   /** Translate a neutral response result into a Jakarta REST response. */
   static Response toResponse(ResponseResult result) {
      Response.ResponseBuilder builder = Response.status(result.status().value());
      if (result.headers() != null) {
         result.headers().headerSet().forEach(header -> {
            // Framing headers are computed by the HTTP server.
            if (!HttpHeaders.TRANSFER_ENCODING.equalsIgnoreCase(header.getKey())
                  && !HttpHeaders.CONTENT_LENGTH.equalsIgnoreCase(header.getKey())) {
               header.getValue().forEach(value -> builder.header(header.getKey(), value));
            }
         });
      }
      if (result.content() != null) {
         builder.entity(result.content());
      }
      return builder.build();
   }

   /** Find the invocation context for this mock request. */
   private MockInvocationContext findInvocationContext(String serviceName, String version,
         ContainerHttpServletRequest request, String method) {
      // Extract resourcePath for matching with correct operation and build the encoded URI fragment.
      String serviceAndVersion = MockControllerCommons.composeServiceAndVersion(serviceName, version);
      String resourcePath = MockControllerCommons.extractResourcePath(request, serviceAndVersion);
      log.debug("Found resourcePath: {}", resourcePath);

      // If serviceName was encoded with '+' instead of '%20', remove them.
      if (serviceName.contains("+")) {
         serviceName = serviceName.replace('+', ' ');
      }

      // Find matching service.
      Service service = serviceRepository.findByNameAndVersion(serviceName, version);
      if (service == null) {
         return new MockInvocationContext(null, null, resourcePath);
      }

      // Find matching operation.
      Operation operation = findOperation(service, method, resourcePath);
      return new MockInvocationContext(service, operation, resourcePath);
   }

   private Operation findOperation(Service service, String method, String resourcePath) {
      // Remove trailing '/' if any.
      String trimmedResourcePath = trimResourcePath(resourcePath);

      Operation result = findOperationByResourcePath(service, method, resourcePath, trimmedResourcePath);

      if (result == null) {
         // We may not have found an Operation because of not exact resource path matching with an operation
         // using a Fallback dispatcher. Try again, just considering the verb and path pattern of operation.
         result = findOperationByPathPattern(service, method, resourcePath);
      }
      return result;
   }

   private Operation findOperationByPathPattern(Service service, String method, String resourcePath) {
      for (Operation operation : service.getOperations()) {
         // Select operation based onto Http verb (GET, POST, PUT, etc ...)
         // ... then check is current resource path matches operation path pattern.
         if (operation.getMethod().equals(method) && operation.getResourcePaths() != null) {
            if (OperationPathPattern.compile(getURIPattern(operation.getName())).matches(resourcePath)) {
               return operation;
            }
         }
      }
      return null;
   }

   private Operation findOperationByResourcePath(Service service, String method, String resourcePath,
         String trimmedResourcePath) {
      for (Operation operation : service.getOperations()) {
         // Select operation based onto Http verb (GET, POST, PUT, etc ...)
         // ... then check is we have a matching resource path.
         if (operation.getMethod().equals(method) && operation.getResourcePaths() != null
               && (operation.getResourcePaths().contains(resourcePath)
                     || operation.getResourcePaths().contains(trimmedResourcePath))) {
            return operation;
         }
         // Check by simple name comparison if no resource path is defined.
         if (operation.getName().equals(method.toUpperCase() + " " + resourcePath)) {
            return operation;
         }
      }
      return null;
   }

   /** Trim the resource path if it ends with a '/'. */
   private String trimResourcePath(String resourcePath) {
      if (resourcePath.endsWith("/")) {
         return resourcePath.substring(0, resourcePath.length() - 1);
      }
      return resourcePath;
   }

   /** Get the short content type without charset information. */
   private String getShortContentType(String contentType) {
      // Sanitize charset information from media-type.
      if (contentType != null && contentType.contains("charset=") && contentType.indexOf(";") >= 1) {
         return contentType.substring(0, contentType.indexOf(";"));
      }
      return contentType;
   }

   /** Validate the parameter constraints and return a single string with violation message if any. */
   private String validateParameterConstraintsIfAny(Operation rOperation, ContainerHttpServletRequest request) {
      if (rOperation.getParameterConstraints() != null) {
         for (ParameterConstraint constraint : rOperation.getParameterConstraints()) {
            String violationMsg = ParameterConstraintUtil.validateConstraint(request, constraint);
            if (violationMsg != null) {
               return violationMsg;
            }
         }
      }
      return null;
   }

   /** Retrieve URI Pattern from operation name (remove starting verb name). */
   private String getURIPattern(String operationName) {
      if (operationName.startsWith("GET ") || operationName.startsWith("POST ") || operationName.startsWith("PUT ")
            || operationName.startsWith("DELETE ") || operationName.startsWith("PATCH ")
            || operationName.startsWith("OPTIONS ")) {
         return operationName.substring(operationName.indexOf(' ') + 1);
      }
      return operationName;
   }

   /** Handle a CORS request putting the correct headers in response. */
   private Response handleCorsRequest(ContainerHttpServletRequest request) {
      // Retrieve and set access control headers from those coming in request.
      List<String> accessControlHeaders = Collections.list(request.getHeaders("Access-Control-Request-Headers"));
      String allowedHeaders = String.join(", ", accessControlHeaders);

      // Apply CORS headers to response with 204 response code.
      Response.ResponseBuilder builder = Response.noContent().header("Access-Control-Allow-Origin", corsAllowedOrigins)
            .header("Access-Control-Allow-Methods", "POST, PUT, GET, OPTIONS, DELETE, PATCH");
      if (!accessControlHeaders.isEmpty()) {
         builder.header("Access-Control-Allow-Headers", allowedHeaders).header("Access-Control-Expose-Headers",
               allowedHeaders);
      }
      return builder.header("Access-Allow-Credentials", String.valueOf(corsAllowCredentials))
            .header("Access-Control-Max-Age", "3600").header("Vary", "Accept-Encoding, Origin").build();
   }

   private Resource findResourceCandidate(Service service) {
      Optional<Resource> candidate = Optional.empty();
      // Try resources marked within mainArtifact first.
      List<Resource> resources = resourceRepository.findMainByServiceId(service.getId());
      if (!resources.isEmpty()) {
         candidate = getResourceCandidate(resources);
      }
      // Else try all the services resources...
      if (candidate.isEmpty()) {
         resources = resourceRepository.findByServiceId(service.getId());
         if (!resources.isEmpty()) {
            candidate = getResourceCandidate(resources);
         }
      }
      return candidate.orElse(null);
   }

   private Optional<Resource> getResourceCandidate(List<Resource> resources) {
      return resources.stream()
            .filter(r -> ResourceType.OPEN_API_SPEC.equals(r.getType()) || ResourceType.SWAGGER.equals(r.getType()))
            .findFirst();
   }
}
