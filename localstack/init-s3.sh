#!/bin/sh
set -eu

BUCKET=notiq-assets-local

awslocal s3api create-bucket --bucket "$BUCKET" || true

awslocal s3api put-public-access-block --bucket "$BUCKET" --public-access-block-configuration \
  BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true

awslocal s3api put-bucket-cors --bucket "$BUCKET" --cors-configuration '{
  "CORSRules": [{
    "AllowedOrigins": ["http://localhost:3000"],
    "AllowedMethods": ["POST", "GET"],
    "AllowedHeaders": ["*"],
    "ExposeHeaders": ["ETag"]
  }]
}'

# Uploads that were never completed keep the tag they were posted with.
awslocal s3api put-bucket-lifecycle-configuration --bucket "$BUCKET" --lifecycle-configuration '{
  "Rules": [{
    "ID": "expire-pending-uploads",
    "Status": "Enabled",
    "Filter": {"Tag": {"Key": "status", "Value": "pending"}},
    "Expiration": {"Days": 1}
  }]
}'
