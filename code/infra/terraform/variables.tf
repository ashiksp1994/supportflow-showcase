variable "tenancy_ocid" {
  description = "Your tenancy's OCID (~/.oci/config). Everything goes in its root compartment."
  type        = string
}

variable "region" {
  description = "Home region: Always Free A1 VMs can only be made there."
  type        = string
  default     = "eu-frankfurt-1"
}

variable "availability_domain" {
  description = "0, 1 or 2. If the apply fails with 'Out of host capacity', try another (or retry later)."
  type        = number
  default     = 0
}

variable "ocpus" {
  description = "Ampere A1 cores (Always Free total: check your tenancy's limit, 2 or 4)."
  type        = number
  default     = 2
}

variable "memory_gb" {
  type    = number
  default = 12
}

variable "ssh_public_keys" {
  description = "Public keys allowed to sign in as ubuntu: yours and the Jenkins agent's (deploy/jenkins/agent-setup.sh)."
  type        = list(string)
}

variable "ssh_source_cidr" {
  description = "Who may reach SSH. Keys only (no passwords); narrow it if your IP is stable."
  type        = string
  default     = "0.0.0.0/0"
}

variable "duckdns_subdomain" {
  type    = string
  default = "supportflow-ai"
}

variable "duckdns_token" {
  description = "From duckdns.org (top of the page after signing in). Set it as TF_VAR_duckdns_token, not in a file."
  type        = string
  sensitive   = true
}

variable "backup_link_expires" {
  description = "When the backup upload link stops working (renew: change the date, apply, update .env on the VM)."
  type        = string
  default     = "2027-12-31T00:00:00Z"
}

variable "budget_alert_email" {
  description = "Where Oracle sends the 'money is being spent' alerts (budget.tf). Put it in terraform.tfvars (git-ignored)."
  type        = string
}
