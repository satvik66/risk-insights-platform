"""Exercise a running local REST service using unique synthetic tenants."""
import json
import uuid
from urllib.request import Request, urlopen
from urllib.error import HTTPError

base = "http://127.0.0.1:8080"
tenant = uuid.uuid4().hex
event = dict(tenant=tenant, timeSec=2591999, type="PAYMENT", account="a", recipient="r",
             amountCents=100, balanceBeforeCents=5000, phoneToken="p")


def score(i, **fields):
    body = dict(event, id=str(i))
    body.update(fields)
    req = Request(base+"/decisions", json.dumps(body).encode(), {"Content-Type": "application/json"})
    with urlopen(req, timeout=15) as r:
        return json.load(r)


first = score(1)
assert first["action"] == "ALLOW"
assert score(2, timeSec=2592000, account="b")["recipientAttempts1h"] == 2
assert score(3, timeSec=2592001, account="c")["reasons"] == ["SHARED_PHONE"]
assert score(1) == first
try:
    score(1, account="changed")
    raise AssertionError("ID conflict accepted")
except HTTPError as err:
    assert err.code == 409
assert score(1, tenant=tenant+"x")["recipientAttempts1h"] == 1
assert score(4, timeSec=2591998)["phoneAccounts30d"] == 1
for i in range(5, 9):
    last = score(i, timeSec=2592002)
assert last["action"] == "DECLINE" and last["recipientAttempts1h"] == 8
assert score(9, timeSec=2595602)["recipientAttempts1h"] == 1
assert score(10, timeSec=5187602)["phoneAccounts30d"] == 1
with urlopen(base+"/recent/"+tenant, timeout=10) as r:
    history = json.load(r)
assert len(history) == 10 and history[0]["id"] == "10"
print("Passed: tenant isolation, time buckets, expiry, late events, scoring, retries, conflicts and history")
