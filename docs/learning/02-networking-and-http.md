# Networking and HTTP

## From first principles

**Problem.** A gateway crosses an HTTP hop and must manage both message semantics and transport.

**Why GateFlow needs it.** Methods, query strings, status codes and framing must be preserved or reconstructed deliberately.

**Mechanism.** TCP provides a byte stream. HTTP parsing derives the request line, headers, and a body boundary. A second hop can use different connection lifetimes and framing.

**Analogy.** A translator listens to a conversation on one line and relays it on a second line.

**Small example.** GET /api/catalog?q=red and HEAD /api/catalog?q=red share a route. HEAD supplies headers and has no response body.

## In GateFlow

GateFlow copies allowable end-to-end headers, forwards raw query and path, and gives Reactor Netty an explicit length for buffered request content.

Read [`src/main/java/com/gateflow/routing/RequestTarget.java`](../../src/main/java/com/gateflow/routing/RequestTarget.java), [`src/main/java/com/gateflow/proxy/ProxyHeaders.java`](../../src/main/java/com/gateflow/proxy/ProxyHeaders.java), [`src/main/java/com/gateflow/proxy/ProxyClient.java`](../../src/main/java/com/gateflow/proxy/ProxyClient.java), [`src/main/java/com/gateflow/config/NettyLimits.java`](../../src/main/java/com/gateflow/config/NettyLimits.java).

### Read the code line by line

1. [RequestTarget.java:26](../../src/main/java/com/gateflow/routing/RequestTarget.java#L26) — ``return URI.create(origin.toString() + rawPath + (rawQuery == null ? "" : "?" + rawQuery));``. The configured origin supplies the authority and the validated request supplies path and query.
2. [ProxyHeaders.java:48](../../src/main/java/com/gateflow/proxy/ProxyHeaders.java#L48) — ``blocked.add("content-length");``. A forwarded body receives new framing rather than reusing a length field.
3. [ProxyClient.java:119](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L119) — ``outgoing.contentLength(request.body().length)``. The client writes a length derived from the actual bytes.
4. [NettyLimits.java:20](../../src/main/java/com/gateflow/config/NettyLimits.java#L20) — ``connection.addHandlerLast(new WriteTimeoutHandler(writeTimeout, TimeUnit.MILLISECONDS))));``. A stalled socket write has its own limit.

## Engineering implications

- **Data structures and algorithms.** URI components, HTTP header multimap and pooled TCP connections.
- **Time and space.** Sanitizing H header entries costs O(H); copying B body bytes costs O(B).
- **Concurrency.** Client and upstream sockets are independently scheduled and pooled.
- **Failure behavior.** A read deadline may fire even when an upstream applied a mutation.
- **Security.** Origin authority, Host and hop metadata cross explicit trust boundaries.
- **Alternative.** Use streaming passthrough with protocol-aware backpressure.
- **Tradeoff.** Buffering simplifies limits and failover decisions but restricts payload size.

## Practice and interview

Compare GET and HEAD responses with curl.exe -i and -I on localhost.

**Question.** Can the proxy forward every header unchanged?

**Answer.** Connection metadata and framing belong to one hop. End-to-end headers are preserved subject to sanitization.
