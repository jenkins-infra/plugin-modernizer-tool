# Contributing to Plugin Modernizer Tool

To learn more about the architecture of the tool, see the [ARCHITECTURE](ARCHITECTURE.md) file.

## Getting Started

1) Clone the repository

2) Install tools

   i. Java 25

   ii. Maven 3.9.15

3) Open the project in your favorite IDE.

## Building the application locally

Once you have installed the tools listed before, you can generate the jar by running the command,

```shell
mvn verify
```

The JAR file will be available at the path `plugin-modernizer-cli/target/jenkins-plugin-modernizer-999999-SNAPSHOT.jar`.

This will run all the tests of the application. You can speed up the process by running the command:

```shell
 mvn package -DskipTests
```

The CLI is a [Quarkus](https://quarkus.io/) command mode application built with the
[Picocli extension](https://quarkus.io/guides/picocli). The JAR is a Quarkus uber-jar, run it with `java -jar`.

To run recipes with this JAR, build it with `mvn install -DskipTests` instead of `package` or `verify`. When the tool runs a recipe, Maven resolves `io.jenkins.plugin-modernizer:plugin-modernizer-core:999999-SNAPSHOT` from your local repository, and only `install` puts it there. Without it the run ends with `Build failed`, and the plugin log (`~/.cache/jenkins-plugin-modernizer-cli/<plugin>/logs/invoker.logs`) shows `Could not find artifact io.jenkins.plugin-modernizer:plugin-modernizer-core:jar:999999-SNAPSHOT`.

To iterate on the CLI, use Quarkus dev mode (live reload) and pass the CLI arguments with `quarkus.args`:

```shell
mvn install -DskipTests -pl plugin-modernizer-core -am
mvn quarkus:dev -pl plugin-modernizer-cli -Dquarkus.args="dry-run --plugins badge --recipe AddCodeOwner"
```

To build the native executable (`plugin-modernizer-cli/target/jenkins-plugin-modernizer-999999-SNAPSHOT`),
use the `native` profile. It needs [Mandrel](https://github.com/graalvm/mandrel) for Java 25 with `GRAALVM_HOME` set,
or Docker to build inside the Quarkus builder image:

```shell
mvn install -DskipTests -pl plugin-modernizer-core -am
mvn verify -Dnative -pl plugin-modernizer-cli -Dquarkus.native.container-build=true
```

The native build needs to know what is used through reflection, resources and class initialization at run time.
This configuration lives in the `nativeimage` package of the CLI, in `application.properties` (`quarkus.native.*`)
and in `META-INF/native-image`. `MainITCase` runs against the native executable when built with `-Dnative`.

Logging uses Quarkus logging (JBoss Log Manager). The console output is configured in
`plugin-modernizer-cli/src/main/resources/application.properties`, per plugin log files are written by `PluginLogHandler`.

## Run on Gitpod

This project includes a .gitpod.yml configuration file, which allows to easily work on it using Gitpod.
When the Gitpod workspace starts, the required versions of Java and Maven are automatically installed.
Also, the following command is executed at startup:

```shell
mvn clean install -DskipTests
```

## Testing Changes

To test the changes, execute the following command:

```shell
mvn test
```

## Code coverage

Run `mvn clean verify -Penable-jacoco` from the repository root to collect unit and
integration test coverage. Docker must be running for the CLI integration tests.
The combined report for core and CLI application code is generated at
`plugin-modernizer-cli/target/site/jacoco/index.html`.

## Proposing Changes

All proposed changes are submitted and reviewed through a GitHub pull request. To submit a pull request:

1) Make sure your changeset is not introducing a regression by running mvn verify

2) Create a branch prefixed with:

   i. feature/ for a new enhancement

   ii. fix/ for a bugfix

   iii. docs/ for documentation changes

3) Commit your changes to this new branch

4) Push the branch to your fork of the repository.

5) In the GitHub Web UI, select the New pull request option

6) Follow the pull request template

7) Click the Create pull request button.

The pull request will be built in [ci.jenkins.io](https://ci.jenkins.io/)
