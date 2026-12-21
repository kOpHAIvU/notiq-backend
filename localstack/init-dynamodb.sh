#!/bin/sh
set -eu

awslocal dynamodb create-table \
  --table-name users \
  --attribute-definitions \
    AttributeName=id,AttributeType=S \
    AttributeName=email,AttributeType=S \
  --key-schema \
    AttributeName=id,KeyType=HASH \
  --global-secondary-indexes \
    "[{\"IndexName\":\"email-index\",\"KeySchema\":[{\"AttributeName\":\"email\",\"KeyType\":\"HASH\"}],\"Projection\":{\"ProjectionType\":\"ALL\"}}]" \
  --billing-mode PAY_PER_REQUEST || true

awslocal dynamodb create-table \
  --table-name pages \
  --attribute-definitions \
    AttributeName=id,AttributeType=S \
    AttributeName=ownerId,AttributeType=S \
    AttributeName=ownerParent,AttributeType=S \
    AttributeName=position,AttributeType=S \
    AttributeName=updatedAt,AttributeType=S \
    AttributeName=trashedAt,AttributeType=S \
    AttributeName=favoritedAt,AttributeType=S \
  --key-schema \
    AttributeName=id,KeyType=HASH \
  --global-secondary-indexes '[
    {"IndexName":"byParent","KeySchema":[{"AttributeName":"ownerParent","KeyType":"HASH"},{"AttributeName":"position","KeyType":"RANGE"}],"Projection":{"ProjectionType":"ALL"}},
    {"IndexName":"byOwnerUpdated","KeySchema":[{"AttributeName":"ownerId","KeyType":"HASH"},{"AttributeName":"updatedAt","KeyType":"RANGE"}],"Projection":{"ProjectionType":"ALL"}},
    {"IndexName":"byOwnerTrashed","KeySchema":[{"AttributeName":"ownerId","KeyType":"HASH"},{"AttributeName":"trashedAt","KeyType":"RANGE"}],"Projection":{"ProjectionType":"ALL"}},
    {"IndexName":"byOwnerFavorite","KeySchema":[{"AttributeName":"ownerId","KeyType":"HASH"},{"AttributeName":"favoritedAt","KeyType":"RANGE"}],"Projection":{"ProjectionType":"ALL"}}
  ]' \
  --billing-mode PAY_PER_REQUEST || true

awslocal dynamodb create-table \
  --table-name page_contents \
  --attribute-definitions AttributeName=pageId,AttributeType=S \
  --key-schema AttributeName=pageId,KeyType=HASH \
  --billing-mode PAY_PER_REQUEST || true

awslocal dynamodb create-table \
  --table-name assets \
  --attribute-definitions \
    AttributeName=id,AttributeType=S \
    AttributeName=pageId,AttributeType=S \
    AttributeName=status,AttributeType=S \
    AttributeName=pendingSince,AttributeType=S \
  --key-schema AttributeName=id,KeyType=HASH \
  --global-secondary-indexes '[
    {"IndexName":"byPage","KeySchema":[{"AttributeName":"pageId","KeyType":"HASH"}],"Projection":{"ProjectionType":"ALL"}},
    {"IndexName":"byStatusCreated","KeySchema":[{"AttributeName":"status","KeyType":"HASH"},{"AttributeName":"pendingSince","KeyType":"RANGE"}],"Projection":{"ProjectionType":"ALL"}}
  ]' \
  --billing-mode PAY_PER_REQUEST || true
