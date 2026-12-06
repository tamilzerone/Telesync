import crypto from "node:crypto";
import { FieldValue } from "firebase-admin/firestore";

export function timingSafeStringEqual(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const bufA = Buffer.from(a, "utf8");
  const bufB = Buffer.from(b, "utf8");
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

export function buildPayuForwardHash({
  key,
  txnid,
  amount,
  productinfo,
  firstname,
  email,
  udf1 = "",
  udf2 = "",
  udf3 = "",
  udf4 = "",
  udf5 = "",
  salt
}) {
  const hashSeq = [
    key,
    txnid,
    amount,
    productinfo,
    firstname,
    email,
    udf1,
    udf2,
    udf3,
    udf4,
    udf5,
    "",
    "",
    "",
    "",
    "",
    salt
  ].join("|");
  return crypto.createHash("sha512").update(hashSeq).digest("hex");
}

export function verifyPayuReverseHash(payload, salt) {
  if (!salt || !payload || typeof payload.hash !== "string") return false;
  const additionalCharges = payload.additionalCharges ? `${payload.additionalCharges}|` : "";
  const reverseSeq =
    additionalCharges +
    [
      salt,
      payload.status || "",
      "",
      "",
      "",
      "",
      "",
      payload.udf5 || "",
      payload.udf4 || "",
      payload.udf3 || "",
      payload.udf2 || "",
      payload.udf1 || "",
      payload.email || "",
      payload.firstname || "",
      payload.productinfo || "",
      payload.amount || "",
      payload.txnid || "",
      payload.key || ""
    ].join("|");
  const expected = crypto.createHash("sha512").update(reverseSeq).digest("hex");
  return timingSafeStringEqual(expected.toLowerCase(), String(payload.hash).toLowerCase());
}

export function verifyRazorpayWebhookSignature(rawBodyBuffer, signatureHeader, webhookSecret) {
  if (!webhookSecret || !signatureHeader || !Buffer.isBuffer(rawBodyBuffer)) return false;
  const expected = crypto
    .createHmac("sha256", webhookSecret)
    .update(rawBodyBuffer)
    .digest("hex");
  return timingSafeStringEqual(expected, String(signatureHeader));
}

export function buildUpiDeepLink({ upiVpa, merchantName, amountInr, orderRef, planName }) {
  const params = new URLSearchParams({
    pa: upiVpa,
    pn: merchantName || "ZERONE Tech",
    tr: orderRef,
    tn: `TeleSchedule ${planName}`,
    am: String(amountInr),
    cu: "INR"
  });
  return `upi://pay?${params.toString()}`;
}

export async function activateSubscriptionForOrder(
  db,
  orderId,
  { gatewayRef = "", reviewedByEmail = "payment-webhook", adminRemark = "Verified automatically" }
) {
  const orderRef = db.collection("payment_orders").doc(orderId);
  return db.runTransaction(async (tx) => {
    const orderSnap = await tx.get(orderRef);
    if (!orderSnap.exists) {
      throw new Error("Payment order not found.");
    }
    const order = orderSnap.data();
    if (order.status === "APPROVED") {
      return { alreadyApproved: true, userId: order.userId };
    }

    const planSnap = await tx.get(db.collection("subscription_plans").doc(order.planId));
    const plan = planSnap.exists ? planSnap.data() : null;

    const userRef = db.collection("users").doc(order.userId);
    const userSnap = await tx.get(userRef);
    const existing = userSnap.exists ? userSnap.data() : {};

    const nowMs = Date.now();
    const baseMs = Math.max(nowMs, Number(existing.expiresAtEpochMs || 0));
    const durationDays = Number(plan?.durationDays || order.durationDays || 30);
    const newExpiryMs = baseMs + durationDays * 86_400_000;

    tx.update(orderRef, {
      status: "APPROVED",
      gatewayRef: gatewayRef || order.gatewayRef || "",
      reviewedByEmail,
      adminRemark,
      updatedAt: FieldValue.serverTimestamp()
    });

    tx.set(
      userRef,
      {
        userId: order.userId,
        email: existing.email || order.userEmail || "",
        displayName: existing.displayName || order.userName || "",
        planId: order.planId,
        planName: plan?.name || order.planName,
        subscriptionStatus: "ACTIVE",
        webAccessEnabled: plan ? Boolean(plan.webAccessEnabled) : true,
        mobileAccessEnabled: plan ? Boolean(plan.mobileAccessEnabled) : true,
        maxSchedules: Number(plan?.maxSchedules || existing.maxSchedules || 25),
        maxBroadcastTargets: Number(plan?.maxBroadcastTargets || existing.maxBroadcastTargets || 50),
        expiresAtEpochMs: newExpiryMs,
        lastPaymentGateway: order.gateway,
        lastPaymentRef: gatewayRef || order.gatewayRef || order.gatewayOrderId,
        adminNote: adminRemark,
        userGroupId: existing.userGroupId || (plan?.webAccessEnabled ? "pro_clients" : "starter_clients"),
        userGroupName: existing.userGroupName || (plan?.webAccessEnabled ? "Pro Office Clients" : "Starter Clients"),
        broadcastEnabled: existing.broadcastEnabled ?? true,
        reportsPollsEnabled: existing.reportsPollsEnabled ?? true,
        cloudSyncEnabled: existing.cloudSyncEnabled ?? true,
        createdAt: existing.createdAt || FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp()
      },
      { merge: true }
    );

    return { alreadyApproved: false, userId: order.userId, expiresAtEpochMs: newExpiryMs };
  });
}
