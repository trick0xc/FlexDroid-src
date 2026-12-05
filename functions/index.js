"use strict";

/**
 * FlexDroid Premium — automatic Pix payments through Mercado Pago.
 *
 * Two HTTPS functions:
 *   createPix  — the signed-in app asks for a Pix charge; returns the copia-e-cola
 *                code and a QR image. The charge carries the account id so the
 *                webhook knows whom to make premium.
 *   mpWebhook  — Mercado Pago calls this when a payment changes. We trust nothing
 *                in the body except the payment id: we fetch the real payment from
 *                Mercado Pago with our secret token and only grant premium when it
 *                is really "approved" and the amount is right. So a forged call
 *                cannot grant premium — there is no real approved payment behind it.
 *
 * The Mercado Pago access token is a secret (MP_ACCESS_TOKEN), never in the code.
 * Set it once with:  firebase functions:secrets:set MP_ACCESS_TOKEN
 */

const { onRequest } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const admin = require("firebase-admin");

admin.initializeApp();

const MP_ACCESS_TOKEN = defineSecret("MP_ACCESS_TOKEN");

// The one-time price, in reais. Keep it in step with the app and config/premium.
const PRICE = 19.90;
const PROJECT = "flexdroid";
const WEBHOOK = "https://us-central1-" + PROJECT + ".cloudfunctions.net/mpWebhook";

/** Creates a Pix charge for the account the Firebase ID token belongs to. */
exports.createPix = onRequest({ secrets: [MP_ACCESS_TOKEN], region: "us-central1" }, async (req, res) => {
  try {
    if (req.method !== "POST") return res.status(405).json({ error: "method" });
    const header = req.headers.authorization || "";
    const idToken = header.startsWith("Bearer ") ? header.slice(7) : "";
    if (!idToken) return res.status(401).json({ error: "no_token" });

    let decoded;
    try {
      decoded = await admin.auth().verifyIdToken(idToken);
    } catch (e) {
      return res.status(401).json({ error: "bad_token" });
    }
    if (decoded.email_verified !== true) return res.status(403).json({ error: "not_verified" });
    const uid = decoded.uid;

    // Already premium: nothing to pay.
    const current = await admin.firestore().doc("premium/" + uid).get();
    if (current.exists && current.data().active === true) return res.json({ premium: true });

    const body = {
      transaction_amount: PRICE,
      description: "FlexDroid Premium",
      payment_method_id: "pix",
      payer: { email: decoded.email },
      external_reference: uid,
      notification_url: WEBHOOK,
    };
    const r = await fetch("https://api.mercadopago.com/v1/payments", {
      method: "POST",
      headers: {
        "Authorization": "Bearer " + MP_ACCESS_TOKEN.value(),
        "Content-Type": "application/json",
        "X-Idempotency-Key": uid + "-" + Date.now(),
      },
      body: JSON.stringify(body),
    });
    const data = await r.json();
    if (!r.ok) {
      console.error("mercadopago create failed", data);
      return res.status(502).json({ error: "mp_create" });
    }
    const tx = ((data.point_of_interaction || {}).transaction_data) || {};
    return res.json({
      code: tx.qr_code || "",
      qrBase64: tx.qr_code_base64 || "",
      paymentId: String(data.id || ""),
    });
  } catch (e) {
    console.error("createPix error", e);
    return res.status(500).json({ error: "server" });
  }
});

/** Mercado Pago notification. Grants premium only after re-checking the payment. */
exports.mpWebhook = onRequest({ secrets: [MP_ACCESS_TOKEN], region: "us-central1" }, async (req, res) => {
  try {
    const body = req.body || {};
    const id = (body.data && body.data.id) || req.query["data.id"] || req.query.id;
    const type = body.type || req.query.type || req.query.topic;
    if (!id || (type && type !== "payment")) return res.status(200).send("ignored");

    const r = await fetch("https://api.mercadopago.com/v1/payments/" + encodeURIComponent(String(id)), {
      headers: { "Authorization": "Bearer " + MP_ACCESS_TOKEN.value() },
    });
    const p = await r.json();
    if (!r.ok) {
      console.error("mercadopago lookup failed", p);
      return res.status(200).send("skip");
    }
    if (p.status === "approved" && p.external_reference && Number(p.transaction_amount) >= PRICE) {
      await admin.firestore().doc("premium/" + p.external_reference).set({
        active: true,
        since: admin.firestore.FieldValue.serverTimestamp(),
        source: "mercadopago",
        paymentId: String(p.id),
      }, { merge: true });
      console.log("premium granted", p.external_reference, p.id);
    }
    // Always 200 so Mercado Pago does not retry forever on our own bugs.
    return res.status(200).send("ok");
  } catch (e) {
    console.error("mpWebhook error", e);
    return res.status(200).send("err");
  }
});
