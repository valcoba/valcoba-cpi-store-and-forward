# Reference

## Headers from your flow

| Header | Required | Meaning |
| --- | --- | --- |
| `ForwardTo` | yes | ProcessDirect address of the target flow, for example `/forward/crm` |
| `ForwardId` | no | ID of the message, for example the order number. Up to 150 letters, digits and `_ . : -`. Without it, an ID is generated. |
| `Content-Type` | no | Is sent to the receiver |
| `SAP_ApplicationID` | no | Searchable in the monitoring. Without it, the ID of the message is used. |

**`ForwardId` must be unique for each message.** A new message with the same ID replaces one that is still waiting.

Do you need other headers in the target flow? Add them to **Allowed Header(s)** in the runtime configuration of Valcoba Store and Forward, Valcoba Forward Resend and the target flow, and to **Request Headers** in the HTTP channel.

## Parameters

| Parameter | Flow | Default | Meaning |
| --- | --- | --- | --- |
| `entry` | Store and Forward | `/valcoba/forward` | Address for your flows |
| `parkAfter` | Store and Forward | `1440` | Minutes after which a message is parked, `0` = never |
| `parkOnStatus` | Store and Forward | `400,413,415,422` | HTTP status codes for which a message is parked immediately, empty = none |
| `retry.interval` | Store and Forward, Resend | `1` | Minutes until the first retry, doubled each time |
| `retry.maxInterval` | Store and Forward, Resend | `60` | Maximum minutes between two retries |
| `address` | Forward to HTTP | `/forward/http` | Value for the header `ForwardTo` |
| `receiver.url` | Forward to HTTP | | Address of the receiver |
| `receiver.credential` | Forward to HTTP | | Name of the User Credentials |

401, 403 and 404 are not in `parkOnStatus` on purpose: an expired password or a receiver that is being updated can be repaired without touching the message.

## Data stores

| Data store | Visibility | Content |
| --- | --- | --- |
| `VALCOBA_FORWARD` | Integration flow | Messages waiting for delivery |
| `VALCOBA_FORWARD_PARKED` | Global | Parked messages |

Both are encrypted. The messages are deleted after 30 days. So keep `parkAfter` well below 30 days (43200 minutes).

## Functions of ValcobaForward.groovy

| Function | Use |
| --- | --- |
| `forwardReceive` | Entry: checks the target, sets ID and time |
| `forwardStored` | After the data store: sets the address and keeps the original message |
| `forwardParked` | For parked messages: sets the address |
| `forwardFailed` | Exception subprocess: throws a clear error for the next retry, or parks the message |

Settings as properties: `forward.entry`, `forward.parkAfter` and `forward.parkOnStatus`.

## Test

```
python3 test/run_tests.py <folder of the unpacked CPI Groovy Tester>
```
