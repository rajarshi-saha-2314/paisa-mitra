-- Rotate a refresh token atomically, detecting reuse.
--
-- Data model (all keys expire with the refresh-token TTL):
--   rt:{sha256(token)}   hash  userId, familyId, state = ACTIVE | USED
--   rtfam:{familyId}     hash  userId, revoked = 0 | 1      (a "family" = every token descended from one login)
--   rtuser:{userId}      set   familyIds                    (lets an MPIN reset revoke all sessions)
--
-- KEYS[1] = rt:{oldHash}, KEYS[2] = rt:{newHash}; ARGV[1] = TTL in ms
-- Returns {outcome, userId, familyId}; outcome = ROTATED | INVALID | REVOKED | REUSED
--
-- Note: rtfam/rtuser keys are derived inside the script, which is fine on a single Redis node
-- (PaisaMitra's setup) but would need hash tags on Redis Cluster.

local userId = redis.call('HGET', KEYS[1], 'userId')
if not userId then
  return {'INVALID', '', ''}            -- unknown or expired token
end
local familyId = redis.call('HGET', KEYS[1], 'familyId')
local state = redis.call('HGET', KEYS[1], 'state')
local familyKey = 'rtfam:' .. familyId

if redis.call('HGET', familyKey, 'revoked') ~= '0' then
  return {'REVOKED', userId, familyId}  -- logged out, reuse-revoked, or family expired
end

if state ~= 'ACTIVE' then
  -- This token was already exchanged once. Either the client retried, or someone stole it.
  -- We can't tell which, so we revoke the WHOLE family: the thief's copy AND the legitimate one.
  redis.call('HSET', familyKey, 'revoked', '1')
  return {'REUSED', userId, familyId}
end

redis.call('HSET', KEYS[1], 'state', 'USED')   -- kept (not deleted) so a later replay is detected
redis.call('HSET', KEYS[2], 'userId', userId, 'familyId', familyId, 'state', 'ACTIVE')
redis.call('PEXPIRE', KEYS[2], ARGV[1])
redis.call('PEXPIRE', familyKey, ARGV[1])
redis.call('PEXPIRE', 'rtuser:' .. userId, ARGV[1])
return {'ROTATED', userId, familyId}
