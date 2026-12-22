# API-key and JWT authentication

## From first principles

**Problem.** The gateway must establish an identity before applying per-client policy.

**Why GateFlow needs it.** Quota and upstream identity must come from verified credentials.

**Mechanism.** An API key is an opaque secret checked against stored material. A JWT is a structured signed assertion; the library verifies the signature and validators enforce claims.

**Analogy.** A key opens one office. A signed visitor pass lists who issued it and where it is valid.

**Small example.** An orders request sends exactly one permitted credential. A public catalog request uses the public quota identity.

## In GateFlow

RequestAuthentication selects one mode, checks duplicate inputs, validates JWT claims and returns a typed Identity.

Read [`src/main/java/com/gateflow/auth/RequestAuthentication.java`](../../src/main/java/com/gateflow/auth/RequestAuthentication.java), [`src/main/java/com/gateflow/proxy/ProxyHeaders.java`](../../src/main/java/com/gateflow/proxy/ProxyHeaders.java).

### Read the code line by line

1. [RequestAuthentication.java:47](../../src/main/java/com/gateflow/auth/RequestAuthentication.java#L47) — ``if (mode == AuthMode.PUBLIC) {``. Public behavior is explicit.
2. [RequestAuthentication.java:76](../../src/main/java/com/gateflow/auth/RequestAuthentication.java#L76) — ``if (MessageDigest.isEqual(key.digest(), digest)) {``. Compare the digest against one configured key.
3. [RequestAuthentication.java:94](../../src/main/java/com/gateflow/auth/RequestAuthentication.java#L94) — ``.macAlgorithm(MacAlgorithm.HS256)``. Pin the expected signature algorithm in the library.
4. [RequestAuthentication.java:97](../../src/main/java/com/gateflow/auth/RequestAuthentication.java#L97) — ``new JwtTimestampValidator(Duration.ZERO),``. Check the token time window.
5. [ProxyHeaders.java:25](../../src/main/java/com/gateflow/proxy/ProxyHeaders.java#L25) — ``outgoing.set(IDENTITY, identity.id());``. Only the verified value crosses the trusted hop.

## Engineering implications

- **Data structures and algorithms.** Key digests, claim validators and typed identities.
- **Time and space.** Opaque key lookup is O(number of configured keys); JWT overhead depends on bounded token size.
- **Concurrency.** Verifier configuration is shared; credential processing is per request.
- **Failure behavior.** Invalid requests receive 401 and do not debit the data-plane quota.
- **Security.** Use high-entropy keys, issuer/audience constraints and separate admin credentials. Keep secrets out of traces.
- **Alternative.** Use a managed identity provider with asymmetric verification and rotation.
- **Tradeoff.** Local shared-secret setup is simple, while every verifier holding that secret can sign claims.

## Practice and interview

Run RequestAuthenticationTest and identify the behavior for public and protected modes.

**Question.** Why check audience after signature verification?

**Answer.** A correctly signed token can still have been issued for a different resource server.
