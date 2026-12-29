"""Loopback-only, closed-loop REST test. Start a fresh lab with an empty ledger."""
import argparse
import asyncio
import collections
import json
import math
import time
import uuid

import aiohttp


async def benchmark(total, clients):
    prefix = uuid.uuid4().hex[:12]
    timings = []
    outcomes = collections.Counter()
    failures = collections.Counter()
    actions = ["ALLOW"] * 90 + ["REVIEW"] * 7 + ["DECLINE"] * 3
    async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=30),
                                     connector=aiohttp.TCPConnector(limit=clients)) as session:
        async def worker(worker_id):
            for i in range(worker_id, total, clients):
                expected = actions[i % 100]
                amount = 120000000 if expected == "DECLINE" else 500
                event = dict(tenant=prefix+"-"+str(i % 16), id=str(i), timeSec=1700000000+i//500,
                             recipient="r"+str(i//3), account="a"+str(i%10000),
                             phoneToken="p"+str(i%10000),
                             type="PAYMENT" if expected=="ALLOW" else "TRANSFER",
                             amountCents=amount, balanceBeforeCents=amount)
                start = time.perf_counter()
                try:
                    async with session.post("http://127.0.0.1:8080/decisions",json=event) as r:
                        r.raise_for_status()
                        result = await r.json()
                        if result["action"] != expected or result["id"] != str(i):
                            failures["wrong decision or ID"] += 1
                        else:
                            outcomes[expected] += 1
                except Exception as ex:
                    failures[type(ex).__name__] += 1
                timings.append((time.perf_counter()-start)*1000)
        begin = time.perf_counter()
        await asyncio.gather(*(worker(i) for i in range(clients)))
        duration = time.perf_counter()-begin
    timings.sort()
    print(json.dumps(dict(requests=total,clients=clients,seconds=round(duration,3),
                          requests_per_second=round(total/duration,2),verified=outcomes,
                          failures=failures,latency_ms={f"p{p}":round(timings[math.ceil(total*p/100)-1],2)
                                                       for p in (50,95,99,100)}),indent=2))
    if failures:
        raise SystemExit(1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--requests",type=int,default=10000)
    parser.add_argument("--clients",type=int,default=32)
    args = parser.parse_args()
    if args.requests < 1 or not 1 <= args.clients <= 256:
        parser.error("Use positive requests and 1 to 256 clients")
    asyncio.run(benchmark(args.requests,args.clients))
