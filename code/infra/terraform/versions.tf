terraform {
  required_version = ">= 1.17"
  required_providers {
    oci = { source = "oracle/oci", version = "~> 10.0" }
  }
  # State in the bucket bootstrap/ made (versioned, locked while a plan or apply runs). The namespace is your
  # tenancy's, given at init:  terraform init -backend-config="namespace=$(cd bootstrap && terraform output -raw namespace)"
  backend "oci" {
    bucket              = "supportflow-tfstate"
    key                 = "supportflow/terraform.tfstate"
    region              = "eu-frankfurt-1"
    auth                = "APIKey"
    config_file_profile = "DEFAULT"
  }
}

provider "oci" {
  region = var.region # API key and user from ~/.oci/config (profile DEFAULT)
}
