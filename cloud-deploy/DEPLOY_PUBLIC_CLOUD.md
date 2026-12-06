# Deploy TeleSchedule to Public Cloud (Google Cloud Run + Firebase)

This folder (`cloud-deploy/`) contains the complete public-cloud web application, separate `/admin` portal, server-verified Indian payment webhooks (PayU India + future Razorpay + Zero-Fee Direct UPI), and 24/7 Cloud TeleSchedule worker—all connected to your existing Firebase project and Firestore database used by the Android app.

- **Firebase Project ID:** `gen-lang-client-0184340009`
- **Firestore Database ID:** `ai-studio-android-telesche-94487271-5568-45e2-9407-4e06872b6f4d`
- **Default Admin Account:** `tamilmaran@gmail.com`

---

## Fast Track: One-Command Deploy (Recommended — Google Cloud Shell)
No local software installation required:
1. Export this project as a ZIP (or push to GitHub) from AI Studio.
2. Open **[Google Cloud Shell](https://shell.cloud.google.com)** in your browser and upload/clone the project.
3. Run one command:

```bash
bash cloud-deploy/deploy.sh
```

The script automatically enables the Google Cloud APIs, generates and stores secrets in **Secret Manager**, deploys both `/` (Client Web Panel) and `/admin` (Admin Portal) to **Cloud Run (`asia-south1`)**, configures the **1-minute Cloud Scheduler** job for 24/7 TeleSchedule delivery, and prints your live HTTPS URLs.

---

## Manual Step-by-Step Alternative

## Fast Track: One-Command Deploy (Recommended — Google Cloud Shell)
No local software installation required:
1. Export this project as a ZIP (or push to GitHub) from AI Studio.
2. Open **[Google Cloud Shell](https://shell.cloud.google.com)** in your browser and upload/clone the project.
3. Run one command:

```bash
bash cloud-deploy/deploy.sh
```

The script automatically enables the Google Cloud APIs, generates and stores secrets in **Secret Manager**, deploys both `/` (Client Web Panel) and `/admin` (Admin Portal) to **Cloud Run (`asia-south1`)**, configures the **1-minute Cloud Scheduler** job for 24/7 TeleSchedule delivery, and prints your live HTTPS URLs.

---

## Manual Step-by-Step Alternative

## Step 1: Prerequisites (One-Time)
1. Export this project as a ZIP (or push to GitHub) from AI Studio and open a terminal inside `cloud-deploy/`.
2. Install the [Google Cloud CLI (`gcloud`)](https://cloud.google.com/sdk/docs/install) and [Firebase CLI (`firebase`)](https://firebase.google.com/docs/cli).
3. In **Firebase Console → Project Settings → Your apps → Add Web App**, register a Web App and copy its **public** `apiKey` and `appId`.
4. Ensure billing (Blaze pay-as-you-go, with generous free tier) is enabled on project `gen-lang-client-0184340009`, and enable required APIs:

```bash
gcloud config set project gen-lang-client-0184340009
gcloud services enable run.googleapis.com cloudbuild.googleapis.com cloudscheduler.googleapis.com secretmanager.googleapis.com
```

---

## Step 2: Store Secrets Safely in Google Cloud Secret Manager
Never hardcode payment secrets or cron keys in code. Store them in Secret Manager:

```bash
# Generate a strong random secret for Cloud Scheduler
openssl rand -hex 32 | gcloud secrets create TELESCHEDULE_CRON_SECRET --data-file=-

# Store your PayU India credentials (skip if using Zero-Fee Direct UPI only for now)
printf "YOUR_PAYU_MERCHANT_KEY"  | gcloud secrets create PAYU_MERCHANT_KEY --data-file=-
printf "YOUR_PAYU_MERCHANT_SALT" | gcloud secrets create PAYU_MERCHANT_SALT --data-file=-
```

Grant your Cloud Run service account access to Firestore and these secrets (the default Compute Engine service account usually has Editor; if needed, grant `roles/secretmanager.secretAccessor` and `roles/datastore.user`).

---

## Step 3: Deploy Public Web App & Admin Portal to Google Cloud Run (Mumbai Region)
Run from inside `cloud-deploy/`:

```bash
gcloud run deploy teleschedule-cloud \
  --source . \
  --region asia-south1 \
  --allow-unauthenticated \
  --set-env-vars "FIREBASE_PROJECT_ID=gen-lang-client-0184340009,FIRESTORE_DATABASE_ID=ai-studio-android-telesche-94487271-5568-45e2-9407-4e06872b6f4d,BOOTSTRAPPED_ADMIN_EMAIL=tamilmaran@gmail.com,SCHEDULE_TIMEZONE=Asia/Kolkata,FIREBASE_WEB_API_KEY=YOUR_WEB_API_KEY,FIREBASE_WEB_AUTH_DOMAIN=gen-lang-client-0184340009.firebaseapp.com,FIREBASE_WEB_APP_ID=YOUR_WEB_APP_ID" \
  --set-secrets "CRON_SECRET=TELESCHEDULE_CRON_SECRET:latest,PAYU_MERCHANT_KEY=PAYU_MERCHANT_KEY:latest,PAYU_MERCHANT_SALT=PAYU_MERCHANT_SALT:latest"
```

Cloud Run will output your live public HTTPS URL (for example: `https://teleschedule-cloud-xxxxx-el.a.run.app`):
- **Client Web Panel:** `https://<YOUR-CLOUD-RUN-URL>/`
- **Separate Admin Portal:** `https://<YOUR-CLOUD-RUN-URL>/admin`

---

## Step 4: Authorize Your Public Domain for Google Sign-In
1. Open **Firebase Console → Authentication → Settings → Authorized domains**.
2. Click **Add domain** and add your Cloud Run hostname (`teleschedule-cloud-xxxxx-el.a.run.app`) and any custom domain (e.g., `app.yourdomain.com`).

---

## Step 5: Enable 24/7 Cloud TeleSchedule (1-Minute Cloud Scheduler Job)
Create a Cloud Scheduler job so active clients' `cloud_schedules` run 24/7 even when their phone is turned off:

```bash
CRON_SECRET_VAL=$(gcloud secrets versions access latest --secret=TELESCHEDULE_CRON_SECRET)

gcloud scheduler jobs create http teleschedule-minute-runner \
  --location asia-south1 \
  --schedule "* * * * *" \
  --time-zone "Asia/Kolkata" \
  --uri "https://<YOUR-CLOUD-RUN-URL>/api/cron/run-schedules" \
  --http-method POST \
  --headers "X-Cron-Secret=${CRON_SECRET_VAL}"
```

---

## Step 6: Configure Indian Payment Gateways
1. **Zero-Fee Direct UPI (Works Immediately):**
   - Sign in at `https://<YOUR-CLOUD-RUN-URL>/admin` → **Gateways** tab → enter your Merchant UPI ID (VPA) and click **Save**.
2. **PayU India (Automatic Instant Activation):**
   - In your PayU Merchant Dashboard, set your webhook / callback URL to:
     `https://<YOUR-CLOUD-RUN-URL>/api/webhooks/payu`
   - Once PayU verifies a payment, the server validates PayU's SHA-512 reverse hash and automatically activates the client's subscription in Firestore.
3. **Razorpay (Optional — Future Update):**
   - When ready in the future, add `RAZORPAY_WEBHOOK_SECRET` to Cloud Secret Manager, attach it to Cloud Run, point Razorpay webhooks to `https://<YOUR-CLOUD-RUN-URL>/api/webhooks/razorpay`, and toggle Razorpay ON in **Admin Portal → Gateways**.

---

## Step 7 (Optional): Connect a Custom Domain via Firebase Hosting
Inside `cloud-deploy/`:

```bash
firebase deploy --only hosting
```

Then go to **Firebase Console → Hosting → Add custom domain** (e.g. `app.yourdomain.com`) for automatic SSL certificates and global CDN routing in front of your Cloud Run service.
