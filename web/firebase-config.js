// Public client-side Firebase Web configuration for Cafe Poker Online.
// Protected by Firestore Security Rules and Firebase Auth Authorized Domains.
export const DEFAULT_FIREBASE_CONFIG = {
  apiKey: "AIzaSyBLF_6Y6IHDN63AWSBKUn9IFyNk3aVSBpA",
  authDomain: "gen-lang-client-0287107943.firebaseapp.com",
  projectId: "gen-lang-client-0287107943",
  storageBucket: "gen-lang-client-0287107943.firebasestorage.app",
  messagingSenderId: "45781793660",
  appId: "1:45781793660:android:de8604d7d3353558cf02f9"
};

export const FIRESTORE_DATABASE_ID =
  "ai-studio-android-lanpoker-ef3d2ba7-bb5f-4490-8730-38fa8b96129c";

const STORAGE_KEY = "cafe_poker_custom_firebase_cfg_v1";

export function loadFirebaseConfig() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return { config: DEFAULT_FIREBASE_CONFIG, databaseId: FIRESTORE_DATABASE_ID };
    const parsed = JSON.parse(raw);
    if (parsed && parsed.apiKey && parsed.projectId && parsed.authDomain) {
      return {
        config: {
          apiKey: String(parsed.apiKey).trim(),
          authDomain: String(parsed.authDomain).trim(),
          projectId: String(parsed.projectId).trim(),
          storageBucket: String(parsed.storageBucket || `${parsed.projectId}.firebasestorage.app`).trim(),
          messagingSenderId: String(parsed.messagingSenderId || "").trim(),
          appId: String(parsed.appId || "").trim()
        },
        databaseId: String(parsed.databaseId || FIRESTORE_DATABASE_ID).trim()
      };
    }
  } catch {
    // ignore corrupted storage
  }
  return { config: DEFAULT_FIREBASE_CONFIG, databaseId: FIRESTORE_DATABASE_ID };
}

export function saveCustomFirebaseConfig(custom) {
  if (!custom) {
    localStorage.removeItem(STORAGE_KEY);
    return;
  }
  localStorage.setItem(STORAGE_KEY, JSON.stringify(custom));
}
