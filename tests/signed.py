"""Run only against an isolated API started with a disposable signing key."""
import base64
from datetime import timedelta
from math import sin, pi
import random
from cryptography.hazmat.primitives.serialization import load_der_public_key
from smoke import a, agent, bearer, Client, datetime, enrolled, heartbeat, os, run, spec, timezone, wid

public = load_der_public_key(base64.b64decode(os.environ["TEST_PUBLIC_KEY"]))
a.call("/scaling/freeze", {"frozen": False})
approver = Client()
invite = a.call("/invitations", dict(email="sre"+run+"@example.org", role="SRE", scope="private"))
approver.signup("sre", invite["token"])
spec["hpaMin"] = 3
agent.call("/agent/heartbeat", heartbeat, headers=bearer, csrf=False)
rng = random.Random(42)
end = datetime.now(timezone.utc).replace(second=0, microsecond=0)
points = []
for i in range(11000, -1, -1):
    cpu = 1.1 + .2*sin(i*pi/720) + rng.gauss(0,.05)
    points.append(dict(spec, at=(end-timedelta(minutes=i)).isoformat(), cpu=cpu, memory=800, rps=500*cpu))
for i in range(0, len(points), 1000):
    agent.call("/agent/metrics", {"samples":points[i:i+1000]}, headers=bearer, csrf=False)
work = "/workloads/"+wid
policy = a.call(work+"/policy")
policy.update(mode="RECOMMEND", target=.4)
a.call(work+"/policy", policy, method="PUT")
rec = a.call(work+"/recommendations", {})
assert rec["approvable"], rec
path = "/recommendations/"+rec["id"]+"/approve"
headers = {"Idempotency-Key": run}
a.call(path, {}, headers=headers, status=403)
assert approver.call(path, {}, headers=headers)["status"] == "QUEUED"
command, = agent.call("/agent/heartbeat", heartbeat, headers=bearer, csrf=False)["commands"]
fields = "id namespace name kind baseline desired expiresAt leaseUntil".split()
payload = "\n".join([enrolled["clusterId"]] + [str(command[f]) for f in fields])
public.verify(base64.b64decode(command["signature"]), payload.encode())
assert command["baseline"] == 3 and 3 < command["desired"] <= 6
assert not agent.call("/agent/heartbeat", heartbeat, headers=bearer, csrf=False)["commands"]
for status in ("APPLIED", "VERIFIED", "RESTORED"):
    agent.call("/agent/result", dict(id=rec["id"],status=status,detail="test"),headers=bearer,csrf=False)
    assert a.call("/recommendations")[0]["status"] == status
print("Two-person approval, signature, single dispatch, lease and audit statuses passed")
