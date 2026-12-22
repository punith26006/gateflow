# Reverse proxy

## From first principles

**Problem.** Clients should address a consistent service endpoint even when internal servers and ports differ.

**Why GateFlow needs it.** GateFlow makes an internal exchange and returns the result without requiring clients to know upstream addresses.

**Mechanism.** A proxy acts as server toward its client and client toward its upstream. Upstream selection and response handling can differ for each exchange.

**Analogy.** A concierge calls a department on behalf of a visitor and relays the answer.

**Small example.** A catalog request hits the local proxy, which asks upstream A and sends the upstream status back.

## In GateFlow

GatewayHandler caps the incoming body. ProxyClient builds the outbound request and aggregates a capped response before forwarding.

Read [`src/main/java/com/gateflow/proxy/GatewayHandler.java`](../../src/main/java/com/gateflow/proxy/GatewayHandler.java), [`src/main/java/com/gateflow/proxy/ProxyClient.java`](../../src/main/java/com/gateflow/proxy/ProxyClient.java).

### Read the code line by line

1. [GatewayHandler.java:104](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L104) — ``return DataBufferUtils.join(request.exchange().getRequest().getBody(), limits.requestBytes())``. Collect incoming data under a byte bound.
2. [ProxyClient.java:116](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L116) — ``var outgoing = client.method(request.method()).uri(request.target().at(node.origin()))``. Construct a separate request using a trusted endpoint.
3. [ProxyClient.java:129](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L129) — ``return response.bodyToMono(byte[].class).defaultIfEmpty(EMPTY).flatMap(body -> {``. Read one bounded upstream response body.
4. [GatewayHandler.java:118](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L118) — ``var builder = ServerResponse.status(reply.status()).headers(headers -> headers.addAll(reply.headers()));``. Return the upstream status with sanitized metadata.

## Engineering implications

- **Data structures and algorithms.** Byte arrays, immutable request target and separate client and server headers.
- **Time and space.** Payload processing is O(B); in-flight buffered memory grows with admitted concurrency.
- **Concurrency.** Cache read and connection acquisition are per request; the HttpClient is shared.
- **Failure behavior.** 502 and 504 distinguish some transport failures from deadlines. An upstream error response may be preserved.
- **Security.** Credentials and forwarded identity are stripped and rebuilt for the upstream.
- **Alternative.** Redirect clients to the service or use Spring Cloud Gateway filters.
- **Tradeoff.** A proxy centralizes policy and adds a network hop and a failure domain.

## Practice and interview

Call the demo catalog and locate the X-Demo-Upstream response header.

**Question.** Why is a reverse proxy different from a redirect?

**Answer.** The gateway performs the outbound request itself and returns its result on the original client connection.
