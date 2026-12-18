-- Token-bucket rate limiter. Runs atomically inside Redis, so refill + consume never race.
-- KEYS[1] = bucket key (hash with fields: tokens, ts)
-- ARGV[1] = capacity (maximum tokens)
-- ARGV[2] = refill rate (tokens per second)
-- ARGV[3] = tokens requested
-- ARGV[4] = key TTL in seconds (idle buckets expire)
-- Returns: { allowed (1/0), remaining tokens (integer), retry-after seconds (integer) }
--
-- Time comes from the Redis server itself (TIME) so application instances with skewed clocks
-- still share one consistent view of elapsed time.

local capacity = tonumber(ARGV[1])
local refill_per_second = tonumber(ARGV[2])
local requested = tonumber(ARGV[3])
local ttl_seconds = tonumber(ARGV[4])

local redis_time = redis.call('TIME')
local now_ms = tonumber(redis_time[1]) * 1000 + math.floor(tonumber(redis_time[2]) / 1000)

local bucket = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
local tokens = tonumber(bucket[1])
local last_ms = tonumber(bucket[2])

if tokens == nil or last_ms == nil then
    tokens = capacity
    last_ms = now_ms
end

local elapsed_ms = math.max(0, now_ms - last_ms)
tokens = math.min(capacity, tokens + (elapsed_ms / 1000.0) * refill_per_second)

local allowed = 0
if tokens >= requested then
    allowed = 1
    tokens = tokens - requested
end

redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'ts', tostring(now_ms))
redis.call('EXPIRE', KEYS[1], ttl_seconds)

local retry_after = 0
if allowed == 0 and refill_per_second > 0 then
    retry_after = math.ceil((requested - tokens) / refill_per_second)
end

return { allowed, math.floor(tokens), retry_after }
