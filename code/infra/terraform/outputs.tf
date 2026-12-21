output "public_ip" {
  value = oci_core_instance.app.public_ip
}

output "ssh" {
  value = "ssh ubuntu@${var.duckdns_subdomain}.duckdns.org"
}

output "backup_upload_url" { # SUPPORTFLOW_BACKUP_URL in the VM's .env:  terraform output -raw backup_upload_url
  value     = oci_objectstorage_preauthrequest.backup_upload.full_path
  sensitive = true
}
