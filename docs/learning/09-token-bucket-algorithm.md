# Token bucket algorithm

## From first principles

**Problem.** A client should be allowed short bursts while sustaining a bounded average rate.

**Why GateFlow needs it.** The orders route needs an independently shared bucket per verified identity.

**Mechanism.** A capacity caps stored tokens. Elapsed time refills the balance. One accepted request spends a token; a denial returns the wait to one available token.

**Analogy.** A bucket fills slowly from a faucet, and each visitor removes one cup.

**Small example.** A four-token bucket refilling two tokens per second can accept four immediately, then one after 500 ms.

## In GateFlow

GateFlow stores integer milli-tokens and takes time from Redis so both replicas use a common authority.

Read [`src/main/resources/lua/token-bucket.lua`](../../src/main/resources/lua/token-bucket.lua).

### Read the code line by line

1. [token-bucket.lua:3](../../src/main/resources/lua/token-bucket.lua#L3) — ``local capacity = tonumber(ARGV[1]) * 1000``. Convert tokens to milli-tokens.
2. [token-bucket.lua:9](../../src/main/resources/lua/token-bucket.lua#L9) — ``local updated = math.max(previous, now)``. Clamp a backward clock against recorded state.
3. [token-bucket.lua:12](../../src/main/resources/lua/token-bucket.lua#L12) — ``local tokens = math.min(capacity, capacity - missing + elapsed * refill)``. Add bounded refill up to the maximum.
4. [token-bucket.lua:16](../../src/main/resources/lua/token-bucket.lua#L16) — ``tokens = tokens - 1000``. Spend one full token when available.
5. [token-bucket.lua:24](../../src/main/resources/lua/token-bucket.lua#L24) — ``redis.call('PEXPIRE', KEYS[1], ttl)``. Forget the state after it could be full again.

## Engineering implications

- **Data structures and algorithms.** A balance, server timestamp, integer arithmetic and expiry.
- **Time and space.** O(1) operations and space per active bucket.
- **Concurrency.** Check, debit and persistence occur inside one atomic script.
- **Failure behavior.** 503 on an inaccessible Redis; a canceled caller can still have spent a committed token.
- **Security.** Capacity and refill are bounded by configuration.
- **Alternative.** Use a leaky bucket or sliding window for different burst semantics.
- **Tradeoff.** Allows bursts and keeps constant state but does not guarantee an exact interval count.

## Practice and interview

Calculate the TTL of a 12-token bucket with no tokens at one token per second, then inspect the fixture.

**Question.** How is a retry time rounded for HTTP?

**Answer.** Use the script’s wait in milliseconds, then round up when expressing Retry-After in seconds.
