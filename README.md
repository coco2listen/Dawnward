# Dawnward

Dawnward is an interview preparation platform built with Java 17, Spring Boot, and Spring Modulith.

## Project identifiers

- Maven coordinates: `com.coco8talk:dawnward`
- Application name and build artifact: `dawnward`
- Java base package: `com.coco8talk.dawnward`
- Application entry point: `com.coco8talk.dawnward.DawnwardApplication`
- Default MySQL database: `dawnward`
- Authentication token and cookie name: `dawnward`

The `com.coco8talk` group and `coco8talk.*` configuration keys retain the author's namespace.

## Prerequisites

- Java 17 (the project targets Java 17)
- Maven 3.9 or later
- Docker, for the integration tests: Testcontainers starts MySQL 8.0 and Redis 7.2
- MySQL 8.0 and Redis 7.2, for running the application locally

## Local development

1. Start MySQL 8.0 and Redis 7.2. With Docker:

   ```sh
   docker run -d --name dawnward-mysql -p 3306:3306 \
     -e MYSQL_ROOT_PASSWORD=your_mysql_password -e MYSQL_DATABASE=dawnward mysql:8.0
   docker run -d --name dawnward-redis -p 6379:6379 redis:7.2
   ```

2. Create the tables and, optionally, the sample data. `sql/create_table_sql.sql` creates the `dawnward` schema itself:

   ```sh
   mysql -h 127.0.0.1 -u root -p < sql/create_table_sql.sql
   mysql -h 127.0.0.1 -u root -p < sql/init_data.sql
   ```

3. Copy the configuration template and fill in the local service values:

   ```sh
   cp src/main/resources/application-template.properties src/main/resources/application.properties
   ```

   `application.properties` is ignored by Git and must not be committed. The template contains placeholders only, no real credentials.

4. Start the application with `mvn spring-boot:run`. The API is served under `/api` on port 8080.

## Build and tests

- `mvn clean verify` compiles the project and runs the unit and integration tests. The integration tests use the `test` profile and `src/test/resources/application-test.yml`, which contains placeholder values only; Testcontainers overrides the datasource and Redis coordinates with containers it starts, so a clean clone needs no local `application.properties` and no running MySQL/Redis, only a working Docker daemon.
- Running the application locally is different: it uses `application.properties` and the real MySQL/Redis instances from steps 1–2.
- The packaged application is `target/dawnward-0.0.1-SNAPSHOT.jar`.

## API contract

OpenAPI metadata and API descriptions are maintained in Java annotations. `OpenApiConfig` registers shared error responses and applies the annotated descriptions in `OpenApiDocumentation` to third-party pagination schemas; these documentation types do not change HTTP payloads.

`docs/api/openapi.json` is the reviewed contract used for Apifox imports. `OpenApiDocsExportTest` compares the complete `/v3/api-docs` response with that contract and checks all local references. Test runs export the runtime document to `target/openapi/openapi.json` without overwriting the reviewed contract.

When an API contract intentionally changes:

1. Run `mvn -Dtest=OpenApiDocsExportTest test`. A contract difference fails the test and reports its JSON Pointer; the runtime export is still available.
2. Review `git diff --no-index -- docs/api/openapi.json target/openapi/openapi.json`.
3. After reviewing the change, copy the export with `cp target/openapi/openapi.json docs/api/openapi.json`.
4. Run the test again and commit the annotation changes together with the updated contract.

## Updating an existing deployment

The rename updates source code, configuration templates, and SQL scripts; it does not migrate an existing database. Set `coco8talk.datasource.database` in your local or deployment configuration to the database that contains your data. To adopt the new database name, back up and migrate the existing data before switching the connection. The initialization scripts are intended for new databases.

Clients must use `dawnward` as the authentication header or cookie name and sign in again after upgrading. Update deployment commands and IDE run configurations to use the new artifact and entry point. Log filenames follow `spring.application.name` and now use the `dawnward` prefix.
