const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { logger } = require("firebase-functions");

initializeApp();

exports.notifyOnNewMessage = onDocumentCreated(
  "conversations/{conversationId}/messages/{messageId}",
  async (event) => {
    const snap = event.data;
    if (!snap) return;

    const message = snap.data() || {};
    const senderId = message.senderId;
    const text = (message.text || "").trim();
    const kemCiphertext = (message.kemCiphertext || "").trim();
    const conversationId = event.params.conversationId;

    if (!senderId) {
      logger.info("Skipping notification: missing sender");
      return;
    }
    // E2EE messages have no plaintext; notify with a generic body so killed-app push works.
    const isEncrypted = !text && kemCiphertext.length > 0;
    const notificationBody = isEncrypted ? "Encrypted message" : text;
    if (!notificationBody) {
      logger.info("Skipping notification: no text or encrypted content");
      return;
    }

    const db = getFirestore();
    const conversationRef = db.collection("conversations").doc(conversationId);
    const conversationSnap = await conversationRef.get();
    if (!conversationSnap.exists) {
      logger.warn("Conversation missing for message", { conversationId });
      return;
    }

    const conversation = conversationSnap.data() || {};
    const participants = conversation.participants || [];
    const recipientIds = participants.filter((uid) => uid && uid !== senderId);
    if (recipientIds.length === 0) return;

    const usernames = conversation.participantUsernames || {};
    const senderName = usernames[senderId]
      ? `@${usernames[senderId]}`
      : "New message";

    const tokens = [];
    for (const recipientId of recipientIds) {
      const tokenSnap = await db
        .collection("users")
        .doc(recipientId)
        .collection("fcmTokens")
        .get();
      tokenSnap.forEach((doc) => {
        const token = doc.get("token");
        if (typeof token === "string" && token.length > 0) {
          tokens.push(token);
        }
      });
    }

    if (tokens.length === 0) {
      logger.info("No FCM tokens for recipients", { conversationId, recipientIds });
      return;
    }

    const response = await getMessaging().sendEachForMulticast({
      tokens,
      notification: {
        title: senderName,
        body: notificationBody.length > 180 ? `${notificationBody.slice(0, 177)}...` : notificationBody,
      },
      data: {
        conversationId,
        senderId,
        type: "chat_message",
        title: senderName,
        body: notificationBody,
      },
      android: {
        priority: "high",
        notification: {
          channelId: "messages",
        },
      },
    });

    const staleTokens = [];
    response.responses.forEach((result, index) => {
      if (!result.success) {
        const code = result.error?.code || "";
        if (
          code.includes("registration-token-not-registered") ||
          code.includes("invalid-registration-token")
        ) {
          staleTokens.push(tokens[index]);
        }
      }
    });

    if (staleTokens.length > 0) {
      const deletions = [];
      for (const recipientId of recipientIds) {
        const tokenSnap = await db
          .collection("users")
          .doc(recipientId)
          .collection("fcmTokens")
          .get();
        tokenSnap.forEach((doc) => {
          if (staleTokens.includes(doc.get("token"))) {
            deletions.push(doc.ref.delete());
          }
        });
      }
      await Promise.all(deletions);
    }

    logger.info("Push notifications sent", {
      conversationId,
      successCount: response.successCount,
      failureCount: response.failureCount,
    });
  }
);
