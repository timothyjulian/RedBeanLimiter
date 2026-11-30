# RedBeanLimiter

Add `@RateLimit` to a Spring bean method to enforce a quota across application instances. RedBeanLimiter runs the decision in Redis before the method starts and tells the caller when to retry.

```java
@RateLimit(value = "search", key = "#p0")
public List<Item> search(String readerId) {
    return catalog.findItems(readerId);
}
```

```yaml
redbeanlimiter:
  key-prefix: catalog-api
  policies:
    search:
      permits: 5
      window: 10s
```

Each reader gets five calls per ten-second window. Omit `key` to use one quota for everyone calling the method. The same namespace, policy name, and reader ID share one Redis counter across instances.

## Try the catalog example

Use JDK 25, Maven 3.6.3+, and Redis. The example connects to Redis on `127.0.0.1:6379`. To start a disposable Redis instance, run this in a separate terminal.

```sh
redis-server --bind 127.0.0.1 --port 6379 --save '' --appendonly no
```

Build and launch the example from the repository root.

```sh
mvn verify
java -jar example/target/redbeanlimiter-example-0.1.0-SNAPSHOT.jar
```

Send four requests within ten seconds. The first three return `200`. The fourth returns `429` with a `Retry-After` header in seconds. A different reader ID gets its own quota.

```sh
for request in 1 2 3 4; do
  curl -si -H 'X-Demo-Reader: robin' http://127.0.0.1:8080/catalog
  printf '\n'
done
```

`GET /catalog/featured` uses an inline quota of two calls per ten seconds across all readers. Run a second copy of the JAR with `--server.port=8081` and split the requests between ports to see the shared limit.

## Use the starter

Run `mvn install` from this repository. Add the starter to a Spring Boot 4.1 application running on Java 25 and use Spring Boot's `spring.data.redis.*` settings to connect to Redis.

```xml
<dependency>
    <groupId>io.github.timothyjulian</groupId>
    <artifactId>redbeanlimiter-spring-boot-starter</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

- **Inline quota.** Use `@RateLimit(value = "featured", permits = 2, window = "10s")` to keep the quota on the method.
- **Named quota.** Use `@RateLimit("search")` and set `redbeanlimiter.policies.search.permits` and `window` in application configuration.
- **Application-provided quota.** Register a `RateLimitPolicyProvider` bean to resolve named policies on each call. Return a `RateLimitPolicy` with both the permit count and window. The bean takes the place of the YAML policy lookup.
- **Separate quotas.** Use a different `redbeanlimiter.key-prefix` for each application or environment that should have independent quotas. The default is `redbeanlimiter`. Policy names start with a letter or digit and can contain ASCII letters, digits, hyphens, and underscores.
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

The first admitted call starts a fixed window. One atomic Lua script creates the expiring counter, increments it for later admissions, or returns its remaining lifetime when the quota is exhausted. Calls may cluster around a window boundary. When a provider changes the quota mid-window, the new permit count applies to subsequent decisions and the new duration applies when the next window starts. [Redis scripting guarantees](https://redis.io/docs/latest/develop/programmability/eval-intro/)

A call consumes a permit before the method runs. Redis errors and invalid policy configuration reach the caller before the method executes. The library throws `RateLimitExceededException` for an exhausted quota and exposes its retry duration. The example shows how a web application maps that exception to HTTP `429`.

## Test

`mvn verify` checks Spring Boot auto-configuration, method interception, policy lookup, and failure behavior. Run the command below against a disposable Redis instance on local port `6379` to also test atomicity and expiration, plus the `429` responses, retry headers, and shared quotas across two running catalog instances.

```sh
mvn verify -Dredbean.test.redis-port=6379
```
