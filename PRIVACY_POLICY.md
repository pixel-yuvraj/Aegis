# Privacy Policy for Aegis

**Last Updated:** February 2026

**Aegis** ("we", "our", or "us") is committed to protecting your privacy and providing a secure, end-to-end encrypted messaging platform. This Privacy Policy describes how information is handled when you use the Aegis application and relay services.

---

## 1. Information We Collect and How It Is Used

### A. Account Information
- **No Phone Numbers Collected:** Aegis operates as a zero-knowledge Ghost Network. We do NOT collect, store, or require phone numbers, SMS OTPs, or government IDs.
- **Hashed Usernames (Blind Indexing):** You choose a local username on your device. The plaintext username is never sent to or stored on our servers. The app computes a client-side `SHA-256` hash of your username (`usernameHash`) solely to allow account authentication and recovery across devices without revealing your identity.
- **Public Keys:** Cryptographic public identity keys and prekey bundles generated on your device are uploaded to our relay server to establish end-to-end encrypted messaging sessions with your contacts.
- **Zero-Knowledge Encrypted Contact Sync:** Your contact list is encrypted locally on your device using an AEAD key derived from your master database key. The server stores an opaque, unreadable `BLOB` to allow contact restoration on new devices. We cannot decrypt or view your contact list.

### B. Encrypted Message Data
- All message bodies, media, and conversation contents are end-to-end encrypted on your device using the **Signal Protocol (Double Ratchet + Post-Quantum Extended Triple Diffie-Hellman)** before transmission.
- Our relay server stores encrypted ciphertext envelopes **at rest** strictly until delivery. **We do not possess the cryptographic keys required to decrypt or read your messages.**

### C. Sealed Sender Metadata Protection
- Outgoing message envelopes use **Sealed Sender** technology, ensuring the relay server cannot observe the identity of the sender when delivering encrypted messages.

---

## 2. Information We Do NOT Collect
- **No Third-Party Analytics or Tracking:** Aegis contains zero ad networks, tracking SDKs, or third-party behavioral analytics tools.
- **No Location Data:** We do not collect, track, or request device GPS or location data.
- **No Contact Book Scraping:** Your phone contact book is never uploaded, scanned, or transmitted to our servers.

---

## 3. Data Storage and Security Practices

### A. On-Device Local Vault Security
- Your local message database is protected using **SQLCipher 256-bit AES database encryption** with active page memory security (`PRAGMA cipher_memory_security = ON;`) and Associated Authenticated Data (AEAD) column encryption.
- Local encryption keys are wrapped using non-exportable, hardware-backed Android Keystore aliases requiring screen unlock.

### B. Emergency Kill Switch and Duress Protection
- Users can trigger an in-app **Emergency Wipe** or enter a duress password to immediately destroy hardware Keystore encryption keys and permanently purge all local database files with zero network latency.

---

## 4. Third-Party Data Sharing
- **We do not sell, rent, share, or monetize any user data.** 
- No personal data or messaging activity is shared with third-party advertisers, data brokers, or analytics partners.

---

## 5. Account Deletion and User Data Control
You retain full control over your account and data:
- **In-App Account Deletion:** You can permanently delete your account and all associated server prekeys, tokens, and waiting envelopes at any time in the app via **Settings > Sign Out / Delete Account**.
- **Local Data Purge:** Deleting your account or choosing "Sever Contact" permanently destroys the local Double Ratchet session keys and conversation history from your device.

---

## 6. Contact Us
If you have questions regarding this Privacy Policy or security practices, please contact us at:
- **Email:** privacy@aegis-app.org
- **Website:** https://aegis-app.org
