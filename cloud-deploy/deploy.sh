#!/usr/bin/env bash
set -euo pipefail

# TeleSchedule Public Cloud — One-Command Deploy Script (Google Cloud Shell / gcloud CLI)
# Usage: bash cloud-deploy/deploy.sh   (or from inside cloud-deploy/: bash deploy.sh)

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

PROJECT_ID="${FIREBASE_PROJECT_ID:-gen-lang-client-0184340009}"
REGION="${CLOUD_RUN_REGION:-asia-south1}"
SERVICE_NAME="${CLOUD_RUN_SERVICE:-teleschedule-cloud}"
DATABASE_ID="${FIRESTORE_DATABASE_ID:-ai-studio-android-telesche-94487271-5568-45e2-9407-4e06872b6f4d}"
ADMIN_EMAIL="${BOOTSTRAPPED_ADMIN_EMAIL:-tamilmaran@gmail.com}"
TIMEZONE="${SCHEDULE_TIMEZONE:-Asia/Kolkata}"
SCHEDULER_JOB="teleschedule-minute-runner"

echo "============================================================"
echo "  TeleSchedule Public Cloud — One-Click Deployment"
echo "  Project : ${PROJECT_ID}"
echo "  Region  : ${REGION}"
echo "  Service : ${SERVICE_NAME}"
echo "============================================================"
echo ""

if ! command -v gcloud >/dev/null 2>&1; then
  echo "Error: gcloud CLI is not installed."
  echo "Tip: Open https://shell.cloud.google.com in your browser (gcloud is pre-installed)."
  exit 1
fi

ACTIVE_ACCOUNT="$(gcloud auth list --filter=status:ACTIVE --format='value(account)' | head -n 1 || true)"
if [[ -z "${ACTIVE_ACCOUNT}" ]]; then
  echo "No active gcloud account found. Launching login..."
  gcloud auth login
fi

echo "[1/7] Setting active Google Cloud project..."
gcloud config set project "${PROJECT_ID}" >/dev/null

echo "[2/7] Enabling required Google Cloud APIs (Cloud Run, Cloud Build, Scheduler, Secret Manager)..."
gcloud services enable \
  run.googleapis.com \
  cloudbuild.googleapis.com \
  cloudscheduler.googleapis.com \
  secretmanager.googleapis.com \
  artifactregistry.googleapis.com

echo ""
echo "[3/7] Firebase Web App Configuration"
echo "Find these in Firebase Console -> Project Settings -> Your apps -> Web App (</>)."
if [[ -z "${FIREBASE_WEB_API_KEY:-}" ]]; then
  read -r -p "Enter FIREBASE_WEB_API_KEY: " FIREBASE_WEB_API_KEY
fi
if [[ -z "${FIREBASE_WEB_APP_ID:-}" ]]; then
  read -r -p "Enter FIREBASE_WEB_APP_ID: " FIREBASE_WEB_APP_ID
fi
if [[ -z "${FIREBASE_WEB_API_KEY}" || -z "${FIREBASE_WEB_APP_ID}" ]]; then
  echo "Error: FIREBASE_WEB_API_KEY and FIREBASE_WEB_APP_ID are required for Google Sign-In on the web."
  exit 1
fi
FIREBASE_WEB_AUTH_DOMAIN="${FIREBASE_WEB_AUTH_DOMAIN:-${PROJECT_ID}.firebaseapp.com}"

upsert_secret() {
  local secret_name="$1"
  local secret_value="$2"
  if gcloud secrets describe "${secret_name}" --project="${PROJECT_ID}" >/dev/null 2>&1; then
    printf "%s" "${secret_value}" | gcloud secrets versions add "${secret_name}" --data-file=- >/dev/null
  else
    printf "%s" "${secret_value}" | gcloud secrets create "${secret_name}" --replication-policy="automatic" --data-file=- >/dev/null
  fi
}

echo ""
echo "[4/7] Configuring Secrets in Google Cloud Secret Manager..."
if ! gcloud secrets describe TELESCHEDULE_CRON_SECRET --project="${PROJECT_ID}" >/dev/null 2>&1; then
  GENERATED_CRON="$(openssl rand -hex 32)"
  upsert_secret "TELESCHEDULE_CRON_SECRET" "${GENERATED_CRON}"
  echo "  - Created TELESCHEDULE_CRON_SECRET."
else
  echo "  - Reusing existing TELESCHEDULE_CRON_SECRET."
fi

SECRETS_ARG="CRON_SECRET=TELESCHEDULE_CRON_SECRET:latest"

read -r -p "Configure PayU India credentials now? (y/N — skip to start with 0%-fee Direct UPI): " SETUP_PAYU
if [[ "${SETUP_PAYU,,}" == "y" || "${SETUP_PAYU,,}" == "yes" ]]; then
  read -r -p "  Enter PayU Merchant Key : " PAYU_KEY_INPUT
  read -r -s -p "  Enter PayU Merchant Salt: " PAYU_SALT_INPUT
  echo ""
  if [[ -n "${PAYU_KEY_INPUT}" && -n "${PAYU_SALT_INPUT}" ]]; then
    upsert_secret "PAYU_MERCHANT_KEY" "${PAYU_KEY_INPUT}"
    upsert_secret "PAYU_MERCHANT_SALT" "${PAYU_SALT_INPUT}"
    echo "  - Stored PayU credentials securely in Secret Manager."
  fi
fi

if gcloud secrets describe PAYU_MERCHANT_KEY --project="${PROJECT_ID}" >/dev/null 2>&1 && \
   gcloud secrets describe PAYU_MERCHANT_SALT --project="${PROJECT_ID}" >/dev/null 2>&1; then
  SECRETS_ARG="${SECRETS_ARG},PAYU_MERCHANT_KEY=PAYU_MERCHANT_KEY:latest,PAYU_MERCHANT_SALT=PAYU_MERCHANT_SALT:latest"
fi

if gcloud secrets describe RAZORPAY_WEBHOOK_SECRET --project="${PROJECT_ID}" >/dev/null 2>&1; then
  SECRETS_ARG="${SECRETS_ARG},RAZORPAY_WEBHOOK_SECRET=RAZORPAY_WEBHOOK_SECRET:latest"
fi

echo "[5/7] Granting Cloud Run service account access to Secret Manager & Firestore..."
PROJECT_NUMBER="$(gcloud projects describe "${PROJECT_ID}" --format='value(projectNumber)')"
COMPUTE_SA="${PROJECT_NUMBER}-compute@developer.gserviceaccount.com"
gcloud projects add-iam-policy-binding "${PROJECT_ID}" \
  --member="serviceAccount:${COMPUTE_SA}" \
  --role="roles/secretmanager.secretAccessor" >/dev/null 2>&1 || true
gcloud projects add-iam-policy-binding "${PROJECT_ID}" \
  --member="serviceAccount:${COMPUTE_SA}" \
  --role="roles/datastore.user" >/dev/null 2>&1 || true

echo "[6/7] Building and deploying TeleSchedule Cloud to Google Cloud Run (${REGION})..."
ENV_VARS="FIREBASE_PROJECT_ID=${PROJECT_ID},FIRESTORE_DATABASE_ID=${DATABASE_ID},BOOTSTRAPPED_ADMIN_EMAIL=${ADMIN_EMAIL},SCHEDULE_TIMEZONE=${TIMEZONE},FIREBASE_WEB_API_KEY=${FIREBASE_WEB_API_KEY},FIREBASE_WEB_AUTH_DOMAIN=${FIREBASE_WEB_AUTH_DOMAIN},FIREBASE_WEB_APP_ID=${FIREBASE_WEB_APP_ID}"

gcloud run deploy "${SERVICE_NAME}" \
  --source "${SCRIPT_DIR}" \
  --region "${REGION}" \
  --allow-unauthenticated \
  --set-env-vars "${ENV_VARS}" \
  --set-secrets "${SECRETS_ARG}"

SERVICE_URL="$(gcloud run services describe "${SERVICE_NAME}" --region "${REGION}" --format='value(status.url)')"
SERVICE_HOST="${SERVICE_URL#https://}"

gcloud run services update "${SERVICE_NAME}" \
  --region "${REGION}" \
  --update-env-vars "PUBLIC_BASE_URL=${SERVICE_URL},ALLOWED_ORIGIN=${SERVICE_URL}" >/dev/null

echo "[7/7] Setting up 24/7 1-Minute Cloud Scheduler job (${SCHEDULER_JOB})..."
CRON_SECRET_VAL="$(gcloud secrets versions access latest --secret=TELESCHEDULE_CRON_SECRET --project="${PROJECT_ID}")"

if gcloud scheduler jobs describe "${SCHEDULER_JOB}" --location="${REGION}" >/dev/null 2>&1; then
  gcloud scheduler jobs update http "${SCHEDULER_JOB}" \
    --location="${REGION}" \
    --schedule="* * * * *" \
    --time-zone="${TIMEZONE}" \
    --uri="${SERVICE_URL}/api/cron/run-schedules" \
    --http-method=POST \
    --update-headers="X-Cron-Secret=${CRON_SECRET_VAL}" >/dev/null
else
  gcloud scheduler jobs create http "${SCHEDULER_JOB}" \
    --location="${REGION}" \
    --schedule="* * * * *" \
    --time-zone="${TIMEZONE}" \
    --uri="${SERVICE_URL}/api/cron/run-schedules" \
    --http-method=POST \
    --headers="X-Cron-Secret=${CRON_SECRET_VAL}" >/dev/null
fi
unset CRON_SECRET_VAL

echo ""
echo "============================================================"
echo "  DEPLOYMENT COMPLETE!"
echo "============================================================"
echo "  Client Web Panel  : ${SERVICE_URL}/"
echo "  Admin Portal      : ${SERVICE_URL}/admin"
echo "  PayU Webhook URL  : ${SERVICE_URL}/api/webhooks/payu"
echo "  24/7 Cron Worker  : Active every 1 minute (${TIMEZONE})"
echo ""
echo "  Final 2 Quick Steps in Browser:"
echo "  1. Open Firebase Console -> Authentication -> Settings -> Authorized domains"
echo "     and add: ${SERVICE_HOST}"
echo "  2. Sign in at ${SERVICE_URL}/admin with ${ADMIN_EMAIL} -> Gateways tab"
echo "     and enter your Merchant UPI ID (VPA) for 0%-fee direct UPI."
echo "============================================================"
