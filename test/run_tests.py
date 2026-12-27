#!/usr/bin/env python3
"""Runs the script with the CPI Groovy Tester: python3 test/run_tests.py <folder of the unpacked tester>"""
import datetime, json, pathlib, shutil, subprocess, sys, tempfile

HERE = pathlib.Path(__file__).resolve().parent
TESTER = pathlib.Path(sys.argv[1]).resolve()
LIBRARY = (HERE.parent / "script" / "ValcobaForward.groovy").read_text(encoding="utf8")
ORDER = '{"order": 4711, "customer": "Zoë & Co"}'
work = pathlib.Path(tempfile.mkdtemp())
failed = 0

# Exceptions cannot be set in the configuration, so the test adds a small function.
(work / "script.groovy").write_text(LIBRARY + '''
def Message failWith(Message message) {
    forwardStored(message)
    message.setBody("changed by the target flow")
    ["ForwardTo", "ForwardId", "ForwardReceivedAt", "Content-Type"].each { message.setHeader(it, "changed") }
    message.setProperty("CamelExceptionCaught", new RuntimeException("outer", new IllegalStateException(message.getProperties().get("testError") as String)))
    return forwardFailed(message)
}
''', encoding="utf8")


def run(function, properties=None, body=ORDER, headers=None):
    out = work / "out"
    shutil.rmtree(out, ignore_errors=True)
    (work / "body.xml").write_text(body, encoding="utf8")
    config = {"script": str(work / "script.groovy"), "body": str(work / "body.xml"), "entryMethod": function, "messageLogEnabled": True,
              "headers": headers or {}, "properties": properties or {}, "credentials": {}}
    (work / "config.json").write_text(json.dumps(config))
    result = subprocess.run(["java", "@jvm.options", "-jar", "target/cpi-groovy-tester.jar", "run", "--config", str(work / "config.json"), "--outdir", str(out)],
                            cwd=TESTER, capture_output=True, text=True, encoding="utf8")
    load = lambda n: json.loads((out / n).read_text(encoding="utf8")) if (out / n).exists() else {}
    body = next((f.read_text(encoding="utf8") for f in out.glob("output.*")), "")
    return {"ok": result.returncode == 0, "console": result.stdout + result.stderr, "body": body, "props": load("properties.json"), "headers": load("headers.json")}


def check(name, condition, detail):
    global failed
    print(("ok      " if condition else "FAILED  ") + name)
    if not condition:
        failed += 1
        print(detail["console"][:700], detail["props"], detail["headers"])


def error(name, r, text):
    check(name, not r["ok"] and text in r["console"], r)


to = {"ForwardTo": "/forward/crm"}
r = run("forwardReceive", headers=to)
check("message gets an ID and a time", r["ok"] and len(r["headers"].get("ForwardId", "")) == 36 and r["headers"]["ForwardId"] == r["props"]["forwardId"] and "ForwardReceivedAt" in r["headers"], r)
check("the message stays unchanged", r["body"].strip() == ORDER, r)
r = run("forwardReceive", headers=dict(to, ForwardId="order-4711"))
check("own ID", r["props"].get("forwardId") == "order-4711" and r["headers"].get("SAP_ApplicationID") == "order-4711" and r["headers"].get("SAP_Receiver") == "/forward/crm", r)
r = run("forwardReceive", headers=dict(to, SAP_ApplicationID="4711"))
check("own application ID stays", r["headers"].get("SAP_ApplicationID") == "4711", r)
error("target is missing", run("forwardReceive"), "the header ForwardTo is missing")
error("target is not an address", run("forwardReceive", headers={"ForwardTo": "https://example.com"}), "must be a ProcessDirect address")
error("target is the entry itself", run("forwardReceive", {"forward.entry": "/valcoba/forward"}, headers={"ForwardTo": "/valcoba/forward"}), "address of the entry itself")
error("ID with other characters", run("forwardReceive", headers=dict(to, ForwardId="a b")), "ForwardId may contain")

ago = lambda m: dict(to, ForwardId="order-4711", **{"Content-Type": "application/json", "ForwardReceivedAt": (datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(minutes=m)).strftime("%Y-%m-%dT%H:%M:%SZ")})
r = run("forwardStored", headers=ago(1))
check("delivery with a key against duplicates", r["props"].get("forwardAddress") == "/forward/crm" and r["headers"].get("Idempotency-Key") == "order-4711" and r["body"].strip() == ORDER, r)
error("ID is not allowed in the flow", run("forwardStored", headers=to), "allowed headers")

http = lambda s: "HTTP operation failed invoking https://crm.example.com/orders with statusCode: " + s
limits = {"forward.parkAfter": "60", "forward.parkOnStatus": "400, 422"}
fail = lambda e, minutes, more=limits: run("failWith", dict(more, testError=e), headers=ago(minutes))


def parked(name, r, text):
    h = r["headers"]
    check(name, r["ok"] and r["body"].strip() == ORDER and h.get("ForwardTo") == "/forward/crm" and h.get("ForwardId") == "order-4711"
          and h.get("Content-Type") == "application/json" and h.get("ForwardReceivedAt", "").startswith("20") and text in r["props"]["forwardError"], r)


error("receiver is down: try again", fail(http("503"), 5), "statusCode: 503 (waiting for 5 of 60 minutes")
error("no connection: try again", fail("Connection refused", 5), "Delivery to /forward/crm has failed: Connection refused (waiting")
error("target flow is missing", fail("No consumers available on endpoint: direct:/forward/crm", 5), "No integration flow is deployed at /forward/crm (waiting")
error("the target flow calls a missing flow itself", fail("No consumers available on endpoint: direct:/other", 5), "Delivery to /forward/crm has failed: No consumers")
parked("receiver is down for too long: parked", fail(http("503"), 61), "503")
parked("message is refused: parked immediately", fail(http("422"), 0), "422")
error("other status codes are tried again", fail(http("404"), 0), "waiting for 0 of 60")
error("a number in the text is not a status", fail("Order 400 is locked", 0), "waiting for 0 of 60")
error("never park", fail(http("503"), 9999, {"forward.parkAfter": "0"}), "statusCode: 503")
error("wrong limit", fail(http("503"), 5, {"forward.parkAfter": "one hour"}), "forward.parkAfter is not a valid number")
r = run("forwardParked", headers=ago(1))
check("parked message goes back to its target", r["props"].get("forwardAddress") == "/forward/crm" and r["headers"].get("Idempotency-Key") == "order-4711", r)

shutil.rmtree(work, ignore_errors=True)
print(f"\n{failed} failed" if failed else "\nAll tests passed")
sys.exit(1 if failed else 0)
