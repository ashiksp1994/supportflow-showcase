# Run once, before the main configuration: creates the bucket that holds Terraform's state. Its own state stays
# local (bootstrap/terraform.tfstate, git-ignored): it manages one bucket, and the bucket can't hold its own state.
#   cd infra/terraform/bootstrap && terraform init && terraform apply -var tenancy_ocid=ocid1.tenancy...
terraform {
  required_version = ">= 1.17"
  required_providers {
    oci = { source = "oracle/oci", version = "~> 10.0" }
  }
}

provider "oci" {
  region = "eu-frankfurt-1" # API key and user from ~/.oci/config (profile DEFAULT)
}

variable "tenancy_ocid" {
  type = string
}

data "oci_objectstorage_namespace" "this" {
  compartment_id = var.tenancy_ocid
}

resource "oci_objectstorage_bucket" "state" {
  compartment_id = var.tenancy_ocid
  namespace      = data.oci_objectstorage_namespace.this.namespace
  name           = "supportflow-tfstate"
  access_type    = "NoPublicAccess"
  versioning     = "Enabled" # every state version kept: a bad apply can be undone
  # Encrypted at rest by Oracle (default); the state holds the backup upload link, nothing else secret.
}

output "namespace" {
  value = data.oci_objectstorage_namespace.this.namespace
}
