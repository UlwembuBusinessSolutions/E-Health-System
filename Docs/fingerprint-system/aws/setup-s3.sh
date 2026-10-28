#!/usr/bin/env bash
# One-time S3 setup with the AWS CLI. Run as an AWS admin.
set -euo pipefail
BUCKET=company-fingerprints
REGION=af-south-1     # Cape Town - keeps biometric data in South Africa

# 1. Create a KMS key for the bucket
KEY_ARN=$(aws kms create-key --region $REGION --description "Fingerprint templates" \
          --query KeyMetadata.Arn --output text)
aws kms create-alias --region $REGION --alias-name alias/fingerprints --target-key-id "$KEY_ARN"

# 2. Create the bucket
aws s3api create-bucket --bucket $BUCKET --region $REGION \
    --create-bucket-configuration LocationConstraint=$REGION

# 3. Block ALL public access
aws s3api put-public-access-block --bucket $BUCKET --public-access-block-configuration \
    BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true

# 4. Versioning (recovery from mistakes; the backend deletes all versions on real deletion)
aws s3api put-bucket-versioning --bucket $BUCKET --versioning-configuration Status=Enabled

# 5. Default encryption with the KMS key
aws s3api put-bucket-encryption --bucket $BUCKET --server-side-encryption-configuration \
  "{\"Rules\":[{\"ApplyServerSideEncryptionByDefault\":{\"SSEAlgorithm\":\"aws:kms\",\"KMSMasterKeyID\":\"$KEY_ARN\"},\"BucketKeyEnabled\":true}]}"

# 6. Only HTTPS, only encrypted uploads
aws s3api put-bucket-policy --bucket $BUCKET --policy file://bucket-policy.json

# 7. IAM user for the backend server (edit ACCOUNT_ID/KEY_ID in backend-iam-policy.json first)
aws iam create-user --user-name fingerprint-backend
aws iam put-user-policy --user-name fingerprint-backend --policy-name fingerprint-s3 \
    --policy-document file://backend-iam-policy.json
aws iam create-access-key --user-name fingerprint-backend

echo "KMS key: $KEY_ARN  (set S3_KMS_KEY_ID to this)"
echo "Put the access key above in the backend server's environment (AWS_ACCESS_KEY_ID / AWS_SECRET_ACCESS_KEY)."
