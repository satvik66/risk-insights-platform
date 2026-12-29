"""Private Lambda adapter for the synthetic decision lab. Invoke using AWS IAM."""
import json
import re
from pathlib import Path

import boto3

DB = boto3.client("dynamodb")
TABLE = "satvik-fraud-lab-v1"
FIELDS = set("tenant id timeSec type account recipient amountCents balanceBeforeCents phoneToken".split())


def valid(e):
    if not isinstance(e, dict) or set(e) != FIELDS:
        return False
    if e["tenant"] not in ("lab", "demo", "check"):
        return False
    if e["type"] not in ("PAYMENT", "TRANSFER", "CASH_IN", "CASH_OUT", "DEBIT"):
        return False
    for k in ("account", "id", "recipient", "phoneToken"):
        if k == "phoneToken" and e[k] is None:
            continue
        if not isinstance(e[k], str) or not re.fullmatch(r"[A-Za-z0-9_-]{1,80}", e[k]):
            return False
    return (all(type(e[k]) is int and 0 <= e[k] < 2**63
                for k in ("amountCents", "balanceBeforeCents", "timeSec"))
            and 1 <= e["timeSec"] <= 253402300799)


def decide(e, history):
    attempts, accounts = 1, {e["account"]} if e["phoneToken"] else set()
    for old, _ in history:
        age = e["timeSec"] - old["timeSec"]
        if 0 <= age < 3600 and old["recipient"] == e["recipient"]:
            attempts += 1
        if 0 <= age < 2592000 and e["phoneToken"] and e["phoneToken"] == old["phoneToken"]:
            accounts.add(old["account"])
    rules = {}
    if e["type"] in ("TRANSFER", "CASH_OUT"):
        if e["amountCents"] > 0 and e["amountCents"] == e["balanceBeforeCents"]:
            rules["FULL_BALANCE"] = 60
        if e["amountCents"] >= 100000000:
            rules["HIGH_VALUE"] = 25
    if attempts >= 8:
        rules["RECIPIENT_BURST"] = 40
    if len(accounts) >= 3:
        rules["SHARED_PHONE"] = 50
    score = min(100, sum(rules.values()))
    action = "DECLINE" if score >= 80 else "REVIEW" if score >= 50 else "ALLOW"
    return dict(id=e["id"], action=action, reasons=list(rules), score=score,
                recipientAttempts1h=attempts, phoneAccounts30d=len(accounts), version="v1")


def response(status, data):
    return {"statusCode": status, "body": data}


def main(request, context):
    if not isinstance(request, dict):
        return response(400, "Invalid request")
    if request.get("op") == "dashboard":
        return response(200, Path(__file__).with_name("index.html").read_text())
    recent = request.get("op") == "recent"
    if recent:
        tenant = request.get("tenant", "lab")
        if tenant not in ("lab", "demo", "check"):
            return response(400, "Invalid tenant")
    else:
        request.setdefault("phoneToken", None)
        if not valid(request):
            return response(400, "Invalid event")
        tenant = request["tenant"]
    key = {"tenant": {"S": tenant}}
    for _ in range(3):
        item = DB.get_item(TableName=TABLE, Key=key, ConsistentRead=True).get("Item", {})
        history = json.loads(item.get("events", {"S": "[]"})["S"])
        if recent:
            return response(200, [d for _, d in history[-20:][::-1]])
        for old, decision in history:
            if old["id"] == request["id"]:
                return response(200, decision) if old == request else response(409, "ID conflict")
        if len(history) >= 100:
            return response(409, "Demo ledger full. Reset this tenant from DynamoDB.")
        decision = decide(request, history)
        history.append([request, decision])
        rev = len(history) - 1
        condition = (dict(ConditionExpression="rev = :old",
                          ExpressionAttributeValues={":old": {"N": str(rev)}})
                     if rev else dict(ConditionExpression="attribute_not_exists(tenant)"))
        try:
            DB.put_item(TableName=TABLE, Item={**key, "rev": {"N": str(rev+1)},
                        "events": {"S": json.dumps(history, separators=(",", ":"))}}, **condition)
            return response(200, decision)
        except DB.exceptions.ConditionalCheckFailedException:
            continue
    return response(409, "Concurrent write. Retry using the same event ID.")
