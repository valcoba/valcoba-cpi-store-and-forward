/*
 * Valcoba CPI Store and Forward  -  ValcobaForward.groovy  -  Version 1.0.0  (Scripts 2.x, Groovy 4)
 * Valcoba AG, Stefan Zimara  -  https://valcoba.com
 * https://github.com/valcoba/valcoba-cpi-store-and-forward  -  Apache License 2.0
 *
 * Your flow hands over a message and is done. This package stores it, delivers it, tries again
 * if the receiver is down, and parks the message if it cannot be delivered.
 *
 * Functions:
 *   forwardReceive   entry: checks the target and gives the message an ID
 *   forwardStored    delivery from the data store, keeps the original message
 *   forwardParked    sends a parked message to its target again
 *   forwardFailed    for the exception subprocess: try again, or park the message
 *
 * Headers from your flow:
 *   ForwardTo   ProcessDirect address of the target flow, e.g. /forward/crm (required)
 *   ForwardId   ID of the message, unique for each message (optional)
 *
 * Settings (properties):
 *   forward.entry         address of the entry, so that a message cannot be sent in a circle
 *   forward.parkAfter     minutes after which a message is parked, empty or 0 = never
 *   forward.parkOnStatus  HTTP status codes for which trying again is useless, e.g. 400, 422
 *
 * Results (properties): forwardAddress, forwardId, and after forwardFailed forwardError
 */
import com.sap.it.script.v2.api.Message
import java.time.Duration
import java.time.Instant

/** Entry. A message without a valid target is refused, so your flow sees the error at once. */
def Message forwardReceive(Message message) {
    String target = target(message)
    String entry = text(message.getProperties().get("forward.entry"))
    if (entry && target == entry) { throw new IllegalArgumentException("ForwardTo is the address of the entry itself: " + target) }

    String id = text(message.getHeaders().get("ForwardId")) ?: UUID.randomUUID().toString()
    if (!(id ==~ /[A-Za-z0-9_.:-]{1,150}/)) {
        throw new IllegalArgumentException("ForwardId may contain up to 150 letters, digits and _ . : - but is: " + shorten(id, 200))
    }
    message.setHeader("ForwardId", id)
    message.setHeader("ForwardReceivedAt", Instant.now().toString())
    message.setProperty("forwardId", id)
    monitor(message, id, target)
    return message
}

/** Delivery from the data store. The target flow may change the message before it fails, so the original is kept. */
def Message forwardStored(Message message) {
    message.setProperty("forwardMessage", message.getBody(byte[]))
    prepare(message)
    return message
}

def Message forwardParked(Message message) {
    prepare(message)
    return message
}

def Message forwardFailed(Message message) {
    def p = message.getProperties()
    String target = text(p.get("forwardAddress"))
    String cause = rootMessage(p.get("CamelExceptionCaught"))
    if (!target || !p.get("forwardMessage")) { throw new IllegalStateException(cause) }

    boolean missing = cause.contains("No consumers available") && cause.contains(target)
    String reason = missing ? "No integration flow is deployed at " + target : "Delivery to " + target + " has failed: " + cause
    message.setProperty("forwardError", reason)

    String status = httpStatus(cause)
    if (status && text(p.get("forward.parkOnStatus")).split(",").collect { it.trim() }.contains(status)) {
        reason += " (parked immediately, because trying again does not help with status " + status + ")"
    } else {
        checkWaitingTime(message, reason, wholeNumber(p.get("forward.parkAfter"), "forward.parkAfter"))
    }

    // The target flow may also have changed the headers.
    message.setHeader("ForwardTo", target)
    message.setHeader("ForwardId", p.get("forwardId"))
    message.setHeader("ForwardReceivedAt", p.get("forwardReceivedAt"))
    if (p.get("forwardContentType")) { message.setHeader("Content-Type", p.get("forwardContentType")) }
    message.setBody(p.get("forwardMessage"))
    def log = messageLogFactory?.getMessageLog(message)
    if (log != null) {
        log.addCustomHeaderProperty("Forward_Parked", text(p.get("forwardId")))
        log.addAttachmentAsString("Why this message is parked", reason, "text/plain")
    }
    return message
}

void prepare(Message message) {
    def h = message.getHeaders()
    String target = target(message)
    String id = text(h.get("ForwardId"))
    if (!id) { throw new IllegalStateException("ForwardId is missing: add it to the allowed headers of the integration flow") }
    message.setProperty("forwardAddress", target)
    message.setProperty("forwardId", id)
    message.setProperty("forwardContentType", text(h.get("Content-Type")))
    message.setProperty("forwardReceivedAt", text(h.get("ForwardReceivedAt")))
    message.setHeader("Idempotency-Key", id)
    monitor(message, id, target)
}

String target(Message message) {
    String target = text(message.getHeaders().get("ForwardTo"))
    if (!target) { throw new IllegalArgumentException("No target: the header ForwardTo is missing") }
    if (!(target ==~ /\/[A-Za-z0-9_.\/-]{1,150}/)) {
        throw new IllegalArgumentException("ForwardTo must be a ProcessDirect address such as /forward/crm, but is: " + shorten(target, 200))
    }
    return target
}

void checkWaitingTime(Message message, String reason, int parkAfter) {
    if (parkAfter == 0) { throw new IllegalStateException(reason) }
    String receivedAt = text(message.getProperties().get("forwardReceivedAt"))
    if (!receivedAt) { throw new IllegalStateException(reason + " (forward.parkAfter has no effect: add ForwardReceivedAt to the allowed headers of the integration flow)") }
    long waiting = Duration.between(Instant.parse(receivedAt), Instant.now()).toMinutes()
    if (waiting < parkAfter) {
        throw new IllegalStateException(reason + " (waiting for " + waiting + " of " + parkAfter + " minutes, then the message is parked)")
    }
}

/** The HTTP adapter writes the status into its message, and this message survives the call of the target flow. */
String httpStatus(String cause) {
    def m = java.util.regex.Pattern.compile("(?i)status ?code:? ?(\\d{3})\\b").matcher(cause)
    return m.find() ? m.group(1) : ""
}

/** Standard headers of Cloud Integration, visible and searchable in the monitoring. */
void monitor(Message message, String id, String target) {
    if (!text(message.getHeaders().get("SAP_ApplicationID"))) { message.setHeader("SAP_ApplicationID", id) }
    message.setHeader("SAP_Receiver", target)
}

String rootMessage(Object error) {
    Throwable t = error instanceof Throwable ? (Throwable) error : null
    if (t == null) { return "unknown error" }
    String result = t.getMessage()
    for (int i = 0; i < 20 && t.getCause() != null && !t.getCause().is(t); i++) {
        t = t.getCause()
        if (t.getMessage()) { result = t.getMessage() }
    }
    return shorten(result ?: t.getClass().getSimpleName(), 1000)
}

String shorten(String s, int max) { return s.length() > max ? s.substring(0, max) + " ..." : s }

String text(Object value) { return value == null ? "" : value.toString().trim() }

int wholeNumber(Object value, String name) {
    String s = text(value)
    if (!s) { return 0 }
    if (!s.isInteger() || s.toInteger() < 0) { throw new IllegalArgumentException(name + " is not a valid number: " + s) }
    return s.toInteger()
}
