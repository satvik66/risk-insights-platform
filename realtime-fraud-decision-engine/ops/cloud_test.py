"""Run the packaged Lambda policy without credentials, networking or DynamoDB."""
import importlib
import sys
import tempfile
import types
import zipfile
from unittest.mock import Mock

with tempfile.TemporaryDirectory() as folder:
    with zipfile.ZipFile("target/lab.zip") as bundle:
        assert bundle.testzip() is None
        assert set(bundle.namelist()) == {"handler.py","index.html"}
        bundle.extractall(folder)
    sys.path.insert(0, folder)
    db = Mock()
    sys.modules["boto3"] = types.SimpleNamespace(client=lambda service: db)
    handler = importlib.import_module("handler")
    assert "Decision lab" in handler.main({"op":"dashboard"},None)["body"]
    db.get_item.return_value = {}
    event = dict(tenant="demo", id="one", timeSec=1, type="TRANSFER", account="a",
                 recipient="b", amountCents=120000000, balanceBeforeCents=120000000)
    response = handler.main(event.copy(), None)
    assert response["body"]["score"] == 85 and response["body"]["action"] == "DECLINE"
    db.get_item.return_value = {"Item":db.put_item.call_args.kwargs["Item"]}
    assert handler.main(event.copy(),None) == response
    assert handler.main(dict(event,account="x"),None)["statusCode"] == 409
    assert db.put_item.call_count == 1
    assert handler.main({"op":"recent","tenant":"demo"},None)["body"] == [response["body"]]
    print("Cloud bundle and idempotency checks passed")
