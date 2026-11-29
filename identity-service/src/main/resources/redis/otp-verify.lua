-- Verify an OTP atomically. Redis runs a script start-to-finish with no other command in between, so:
--   * two parallel verifies of the correct OTP: exactly one sees it and consumes it, the other gets ALREADY_USED
--   * parallel wrong guesses can't slip past the attempt limit (no read-then-write race)
--
-- KEYS[1] = OTP hash key, KEYS[2] = OTP state key
-- ARGV[1] = candidate HMAC, ARGV[2] = max attempts, ARGV[3] = state TTL in ms
-- Returns {status, attemptsRemaining} as strings.

local mac = redis.call('HGET', KEYS[1], 'mac')

if not mac then
  -- No live OTP: the state marker tells us why.
  local state = redis.call('GET', KEYS[2])
  if state == 'USED' then return {'ALREADY_USED', '0'} end
  if state == 'LOCKED' then return {'ATTEMPTS_EXCEEDED', '0'} end
  if state == 'ISSUED' then return {'EXPIRED', '0'} end  -- issued, but its 5 minutes ran out
  return {'NOT_FOUND', '0'}
end

if mac == ARGV[1] then
  -- Correct: consume it (one-time use) and remember that it was used.
  redis.call('DEL', KEYS[1])
  redis.call('SET', KEYS[2], 'USED', 'PX', ARGV[3])
  return {'VERIFIED', '0'}
end

-- Wrong code (or right code for a different amount/reference: the HMAC differs).
local attempts = redis.call('HINCRBY', KEYS[1], 'attempts', 1)
local remaining = tonumber(ARGV[2]) - attempts
if remaining <= 0 then
  redis.call('DEL', KEYS[1])
  redis.call('SET', KEYS[2], 'LOCKED', 'PX', ARGV[3])
  return {'ATTEMPTS_EXCEEDED', '0'}
end
return {'INVALID', tostring(remaining)}
