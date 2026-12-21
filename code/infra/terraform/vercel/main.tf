# The showcase site: a Vercel project built from the PUBLIC repo supportflow-showcase (folder site/).
# Every push there (showcase/publish.sh --push) deploys it.
#
# Once:  install the Vercel GitHub app for that repo (Vercel dashboard → Add New → Project → Import from GitHub),
#        create a token (Vercel → Account Settings → Tokens), then:
#   export VERCEL_API_TOKEN=...      # never in a file
#   terraform init -backend-config="namespace=$(cd ../bootstrap && terraform output -raw namespace)"
#   terraform apply
terraform {
  required_version = ">= 1.17"
  required_providers {
    vercel = { source = "vercel/vercel", version = "~> 5.33" }
  }
  backend "oci" {
    bucket              = "supportflow-tfstate"
    key                 = "showcase/terraform.tfstate"
    region              = "eu-frankfurt-1"
    auth                = "APIKey"
    config_file_profile = "DEFAULT"
  }
}

provider "vercel" {} # token from VERCEL_API_TOKEN

variable "repo" {
  type    = string
  default = "ashiksp1994/supportflow-showcase"
}

resource "vercel_project" "showcase" {
  name           = "supportflow-showcase"
  framework      = "vite"
  root_directory = "site"

  git_repository = {
    type              = "github"
    repo              = var.repo
    production_branch = "main"
  }
}

output "url" {
  value = "https://${vercel_project.showcase.name}.vercel.app"
}
