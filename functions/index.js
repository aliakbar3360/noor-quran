const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

const db = getFirestore();
const ADMIN_EMAIL = "imohammadiofficial@gmail.com";

exports.sendBroadcast = onCall(
  { region: "europe-west1", enforceAppCheck: false },
  async (request) => {
    const email = request.auth?.token?.email?.toLowerCase();
    if (!request.auth || email !== ADMIN_EMAIL) {
      throw new HttpsError("permission-denied", "فقط مدیر اصلی اجازه ارسال اعلان دارد.");
    }

    const title = String(request.data?.title || "").trim();
    const body = String(request.data?.body || "").trim();
    if (!title || !body || title.length > 80 || body.length > 1000) {
      throw new HttpsError("invalid-argument", "عنوان و متن اعلان الزامی است؛ عنوان حداکثر ۸۰ و متن حداکثر ۱۰۰۰ نویسه.");
    }

    const snapshot = await db.collection("pushTokens").get();
    const tokens = [...new Set(snapshot.docs.map((doc) => doc.get("token")).filter(Boolean))];
    if (tokens.length === 0) {
      return { success: true, sent: 0, failed: 0, message: "هنوز دستگاهی برای دریافت اعلان ثبت نشده است." };
    }

    let sent = 0;
    let failed = 0;
    const invalidTokens = [];
    for (let i = 0; i < tokens.length; i += 500) {
      const batch = tokens.slice(i, i + 500);
      const response = await getMessaging().sendEachForMulticast({
        tokens: batch,
        notification: { title, body },
        data: { type: "admin_broadcast" }
      });
      sent += response.successCount;
      failed += response.failureCount;
      response.responses.forEach((result, index) => {
        if (!result.success && ["messaging/invalid-registration-token", "messaging/registration-token-not-registered"].includes(result.error?.code)) {
          invalidTokens.push(batch[index]);
        }
      });
    }

    if (invalidTokens.length) {
      const stale = await db.collection("pushTokens").where("token", "in", invalidTokens.slice(0, 30)).get();
      const batch = db.batch();
      stale.docs.forEach((doc) => batch.delete(doc.ref));
      await batch.commit();
    }

    await db.collection("notificationHistory").add({
      title, body, sent, failed, createdAt: FieldValue.serverTimestamp(), sender: ADMIN_EMAIL
    });

    return { success: true, sent, failed };
  }
);


// Publish an archived in-app message. Only the authenticated primary admin may write.
exports.publishAdminMessage = onCall(
  { region: "europe-west1", enforceAppCheck: false },
  async (request) => {
    const email = request.auth?.token?.email?.toLowerCase();
    if (!request.auth || email !== ADMIN_EMAIL) {
      throw new HttpsError("permission-denied", "فقط مدیر اصلی اجازه انتشار پیام دارد.");
    }

    const title = String(request.data?.title || "").trim();
    const body = String(request.data?.body || "").trim();
    if (!title || !body || title.length > 100 || body.length > 3000) {
      throw new HttpsError("invalid-argument", "عنوان و متن پیام الزامی است؛ عنوان حداکثر ۱۰۰ و متن حداکثر ۳۰۰۰ نویسه.");
    }

    const ref = await db.collection("publicMessages").add({
      title,
      body,
      sender: ADMIN_EMAIL,
      createdAt: FieldValue.serverTimestamp()
    });

    return { success: true, id: ref.id };
  }
);
