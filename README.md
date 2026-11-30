# RedBeanLimiter

RedBeanLimiter is a Spring Boot starter for method-level rate limiting. It uses Redis to enforce one fixed-window quota across application instances. Define a quota on a method, look it up by name, or supply it on each call.

## Install from GitHub

Use JDK 25 and Maven 3.6.3+ to build the starter. This release targets Spring Boot 4.1.3. From a checkout, install the starter and its parent POM into your local Maven repository.

```sh
git clone https://github.com/timothyjulian/RedBeanLimiter.git
cd RedBeanLimiter
mvn -pl starter -am install
```

Add this dependency to your application's `pom.xml`. For a tagged release, you can also use [GitHub Packages](#install-from-github-packages).

```xml
<dependency>
    <groupId>io.github.timothyjulian</groupId>
    <artifactId>redbeanlimiter-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

Connect your application to Redis using Spring Boot's `spring.data.redis.host` and `spring.data.redis.port` settings. The defaults are `localhost` and `6379`.

## Limit a method

This Spring bean admits three calls per reader in a ten-second window. A fourth call through the bean's proxy throws `RateLimitExceededException`, which carries the time until another call can succeed.

```java
import io.github.timothyjulian.redbeanlimiter.RateLimit;
import org.springframework.stereotype.Service;

@Service
public class GreetingService {
    @RateLimit(value = "greeting", key = "#p0", permits = 3, window = "10s")
    public String greet(String reader) {
        return "Hello, " + reader;
    }
}
```

### Change the quota at runtime

Add `@DynamicRateLimit` to a Spring bean method to enforce a quota that can change while the application is running. On each call, the selected Spring bean supplies the Redis key, limit, window, and time unit. Application instances that return the same key share a counter.

```java
@DynamicRateLimit(sourceContext = "catalog", source = CatalogRateLimitSourceData.class)
public List<String> catalog(@RequestHeader("X-Demo-Reader") String reader) {
    return List.of("Juniper lamp", "Fern bookshelf");
}
```

Implement `DynamicRateLimitSourceData` and register it as a Spring bean. If Spring exposes the bean through a JDK proxy, use its source interface in the annotation. Its `getKey`, `getLimit`, `getWindow`, and `getTimeUnit` methods receive `sourceContext`. The catalog source reads the reader ID from the current request and the quota from Spring configuration. A source can also read from a database or another application-owned store. [CatalogRateLimitSourceData.java](example/src/main/java/io/github/timothyjulian/redbeanlimiter/example/CatalogRateLimitSourceData.java)

`getKey` returns the full Redis key, including any application or environment prefix the source needs. The limit and window must be positive, and the window must be a whole number of milliseconds. `RateLimitExceededException.getPolicy()` reports `sourceContext` for dynamic quotas.

## Try the catalog example

Use JDK 25, Maven 3.6.3+, and Redis. The example connects to Redis on `127.0.0.1:6379`. To start a disposable Redis instance, run this in a separate terminal.

```sh
redis-server --bind 127.0.0.1 --port 6379 --save '' --appendonly no
```

Build and launch the example from the repository root.

```sh
mvn verify
java -jar example/target/redbeanlimiter-example-0.1.0.jar
```

Send four requests within ten seconds. The first three return `200`. The fourth returns `429` with a `Retry-After` header in seconds. A different reader ID gets its own quota.

```sh
for request in 1 2 3 4; do
  curl -si -H 'X-Demo-Reader: robin' http://127.0.0.1:8080/catalog
  printf '\n'
done
```

The catalog reads `catalog.quota.permits` and `catalog.quota.window` on each request. These settings default to the existing `redbeanlimiter.policies.catalog.*` values. Use `catalog.quota.permits` for limits above 2,147,483,647. The example keeps the per-reader Redis keys used by the earlier `@RateLimit` catalog.

`GET /catalog/featured` uses an inline quota of two calls per ten seconds across all readers. Run a second copy of the JAR with `--server.port=8081` and split the requests between ports to see the shared limit.

## Configure quotas

- **Inline quota.** Use `@RateLimit(value = "featured", permits = 2, window = "10s")` to keep the quota on the method.
- **Named quota.** Use `@RateLimit("search")` and set `redbeanlimiter.policies.search.permits` and `window` in application configuration.
- **Application-provided quota.** Register a `RateLimitPolicyProvider` bean to resolve named policies on each call. Return a `RateLimitPolicy` with both the permit count and window. The bean takes the place of the YAML policy lookup.
- **Separate `@RateLimit` quotas.** Use a different `redbeanlimiter.key-prefix` for each application or environment that should have independent quotas. The default is `redbeanlimiter`. Policy names start with a letter or digit and can contain ASCII letters, digits, hyphens, and underscores.
- **Disable enforcement.** Set `redbeanlimiter.enabled=false`. The limiter is enabled by default. The setting accepts Spring boolean values such as `true` and `1` or `false` and `0`. A blank or invalid value stops startup.

Use a public Spring bean method called through its proxy. Calls through `this` bypass Spring AOP. A `key` expression must return a nonblank string. Use `#p0` for the first argument or a name such as `#readerId` when the application is compiled with `-parameters`. In an application with authenticated callers, derive the key from their verified identity. [Spring AOP proxy behavior](https://docs.spring.io/spring-framework/reference/core/aop/proxying.html)

## How enforcement works

```mermaid
sequenceDiagram
    participant Caller
    participant Aspect as Spring AOP
    participant Redis
    participant Method
    Caller->>Aspect: Call annotated method
    Aspect->>Redis: Check and consume one permit
    alt Permit available
        Redis-->>Aspect: Allowed
        Aspect->>Method: Invoke once
        Method-->>Caller: Return or throw
    else Window exhausted
        Redis-->>Aspect: Milliseconds until reset
        Aspect-->>Caller: RateLimitExceededException
    end
```

The first admitted call starts a fixed window. One atomic Lua script creates the expiring counter, increments it for later admissions, or returns its remaining lifetime when the quota is exhausted. Calls may cluster around a window boundary. When the quota changes mid-window, the new limit applies to subsequent decisions and the new duration applies when the next window starts. [Redis scripting guarantees](https://redis.io/docs/latest/develop/programmability/eval-intro/)

A call consumes a permit before the method runs. The library throws `RateLimitExceededException` for an exhausted quota and exposes its retry duration. The example maps that exception to HTTP `429`.

If a source lookup throws `InterruptedException`, `@DynamicRateLimit` restores the thread's interrupt flag and propagates the exception before invoking the method. For other source lookup exceptions and Redis failures, it logs a warning and allows the call. Invalid quota values returned by the source fail before the method runs. `@RateLimit` propagates Redis errors and invalid policy configuration to the caller.

## Test

`mvn verify` checks Spring Boot auto-configuration, method interception, policy lookup, and failure behavior. Run the command below against a disposable Redis instance on local port `6379` to also test atomicity, expiration, live quota changes, and shared quotas with `429` responses and retry headers across two running catalog instances.

```sh
mvn verify "-Dredbean.test.redis-port=6379"
```

## Install from GitHub Packages

Once a release has been published to GitHub Packages, add this repository to your application's `pom.xml` alongside the starter dependency shown above.

```xml
<repositories>
    <repository>
        <id>github-redbeanlimiter</id>
        <url>https://maven.pkg.github.com/timothyjulian/RedBeanLimiter</url>
    </repository>
</repositories>
```

GitHub's Maven registry requires authentication even for public packages. Set `GITHUB_USER` to your GitHub username and `GITHUB_PACKAGES_TOKEN` to a personal access token (classic) with `read:packages` and read access to the repository. Add this entry under `<servers>` in your user `~/.m2/settings.xml`. [GitHub Maven registry documentation](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-apache-maven-registry)

```xml
<server>
    <id>github-redbeanlimiter</id>
    <username>${env.GITHUB_USER}</username>
    <password>${env.GITHUB_PACKAGES_TOKEN}</password>
</server>
```

## Publish a release

Set the version in the root POM and both module parents. Update the dependency and example JAR name in this README. Publish a GitHub Release for that commit with a matching tag, such as `v0.1.0`. GitHub Actions runs the full Redis test suite, checks the tag, and publishes the parent POM, starter JAR, sources, and Javadocs to GitHub Packages using its built-in token. The catalog stays available as a source example.

## License

Copyright 2026 Timothy Julian. Released under the [Apache License 2.0](LICENSE).
