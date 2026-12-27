![Valcoba CPI Store and Forward](docs/images/banner.png)

# Valcoba CPI Store and Forward

English | [Deutsch](README.de.md)

The receiver is down for 20 minutes, and somebody has to send all the messages again by hand. This package for SAP Cloud Integration takes over that job: your flow hands over the message and is done. The package stores it, delivers it, tries again if necessary, and parks it if nothing helps.

- **Your flow does not wait:** It is finished as soon as the message is stored.
- **Tries again, but not forever:** After 1, 2, 4 ... minutes, at most every 60 minutes. After a limit you choose, the message is parked and fails for good, so your alerting notices it.
- **Knows when trying again is useless:** If the receiver refuses the message itself, for example with status 422, it is parked immediately.
- **Nothing has to be created again:** Fix the cause, deploy one flow, and all parked messages are sent.
- **One package for all receivers:** Every receiver only needs a tiny target flow. A template for HTTP is included.
- **No JMS queues needed.** The data store of Cloud Integration is enough.

## How it works

| Step | Flow | What happens |
| --- | --- | --- |
| 1 | Your flow | Sets the header `ForwardTo` and calls `/valcoba/forward` |
| 2 | Valcoba Store and Forward | Stores the message, delivers it, tries again, parks it |
| 3 | Target flow, for example Valcoba Forward to HTTP | Sends the message to the receiver |
| if needed | Valcoba Forward Resend | Delivers the parked messages |

## Set up

1. Create a package in SAP Cloud Integration and add [the ZIP files](package) with **Add > Script Collection** or **Integration Flow** and **Upload**. You need **Scripts 2.x**.
2. Deploy the script collection `Valcoba_CPI_Forward`, then **Valcoba Store and Forward**.
3. In **Valcoba Forward to HTTP**, enter the address and the credentials of your receiver with **Configure** and deploy it. For more receivers, copy the flow and give each copy its own `address`, for example `/forward/crm`. Other types of authentication can be selected in the HTTP channel.
4. In your flow, set the header `ForwardTo` to this address in a Content Modifier, and call `/valcoba/forward` with a **ProcessDirect** receiver.

You can also use your own flow as the target. It only needs a ProcessDirect sender. **Important:** If it has an exception subprocess with a normal end, the package thinks that everything is fine. Use an error end event there.

## Try it

The folder [demo](demo) contains a receiver that you can break on purpose, and a sender.

1. Enter your own runtime as the address in **Valcoba Forward to HTTP**: `https://<runtime>/http/valcoba/forward-demo`, with the client ID and client secret of a service key (plan **integration-flow**) as User Credentials.
2. Deploy **Valcoba Forward Demo Receiver**. It answers with status 503, so it is down.
3. Deploy **Valcoba Forward Demo Sender**. It sends one order per deployment. The delivery gets the status **Retry**.
4. Set the parameter `status` of the receiver to `200` and deploy it. The order arrives with the next retry.
5. Set `status` to `422` and deploy receiver and sender again. This order is parked immediately.

## If something goes wrong

| Case | What happens |
| --- | --- |
| The header `ForwardTo` is missing or wrong | Your flow gets the error immediately |
| Receiver cannot be reached, status 503, 429, 404 ... | Clear error, tried again |
| No target flow | Clear error, tried again. Deploy the flow and the message is delivered. |
| Status 400, 413, 415 or 422 | Parked immediately. You can change the list with `parkOnStatus`. |
| Still not delivered after `parkAfter` minutes (24 hours) | Original message in the data store `VALCOBA_FORWARD_PARKED`, message status **Failed**, with the reason as an attachment |

### Deliver parked messages

1. Fix the cause.
2. Deploy **Valcoba Forward Resend**.
3. When the data store is empty, undeploy the flow. Otherwise it would send new parked messages at once, even if nobody has looked at them.

**Parked messages are deleted after 30 days.** Make sure that someone gets the alert.

[All settings](docs/reference.md)

## Good to know

- **Not for questions and answers.** If your flow needs the response of the receiver, it has to wait for it. No storage can help there.
- **When fetching files, you usually don't need this.** With SFTP and SMB senders, a file normally stays on the server if the processing fails. This package is for the way to the receiver.
- **The order is not guaranteed.** If a message has to wait, later ones overtake it.
- **The same message can arrive twice,** for example if the receiver processes it but the answer gets lost. That is why every attempt sends the same `Idempotency-Key` in the HTTP header. The receiver has to check it.
- **A slow receiver slows down the others,** because the messages are delivered one after the other. Give it its own copy of the flow with its own `entry` and its own data stores.
- **Set up your alerting for Valcoba Store and Forward, not for the target flow.** The target flow has the status **Failed** after every single attempt. Store and Forward stays on **Retry** and only gets **Failed** when the message is parked.
- **For large volumes, use JMS queues** if your edition includes them. The size of the data store is limited.
- For IDocs and ABAP proxies: see [Valcoba CPI Routing](https://github.com/valcoba/valcoba-cpi-routing).
- The script is tested automatically with our [CPI Groovy Tester](https://github.com/valcoba/v-cpi-groovy-tester). The flows have run on SAP Cloud Integration with the demo.

## Support

Open an issue or write to sap.services@valcoba.com. Your interfaces wake somebody up at night? [Valcoba](https://valcoba.com) helps you to change that.

## License

[Apache License 2.0](LICENSE), Copyright 2026 Valcoba AG. Provided as is, without warranty. Please test before productive use.
