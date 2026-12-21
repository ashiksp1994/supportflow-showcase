# Nightly database dumps (deploy/backup.sh) go to this bucket through a write-only link, and expire after 30 days.
data "oci_objectstorage_namespace" "this" {
  compartment_id = var.tenancy_ocid
}

resource "oci_objectstorage_bucket" "backups" {
  compartment_id = var.tenancy_ocid
  namespace      = data.oci_objectstorage_namespace.this.namespace
  name           = "supportflow-backups"
  access_type    = "NoPublicAccess"
}

# Object Storage may only delete old objects (the lifecycle rule) once the tenancy allows it to.
resource "oci_identity_policy" "object_lifecycle" {
  compartment_id = var.tenancy_ocid
  name           = "supportflow-object-lifecycle"
  description    = "Lets Object Storage apply lifecycle rules (expire old backups)"
  statements     = ["Allow service objectstorage-${var.region} to manage object-family in tenancy"]
}

resource "oci_objectstorage_object_lifecycle_policy" "backups" {
  namespace = data.oci_objectstorage_namespace.this.namespace
  bucket    = oci_objectstorage_bucket.backups.name
  rules {
    name        = "expire-after-30-days"
    action      = "DELETE"
    is_enabled  = true
    target      = "objects"
    time_amount = 30
    time_unit   = "DAYS"
  }
  depends_on = [oci_identity_policy.object_lifecycle]
}

# Pre-authenticated request: a URL that can add objects to the bucket and do nothing else (no listing, reading or
# deleting), so a broken-into VM can't read or wipe older backups.
resource "oci_objectstorage_preauthrequest" "backup_upload" {
  namespace    = data.oci_objectstorage_namespace.this.namespace
  bucket       = oci_objectstorage_bucket.backups.name
  name         = "backup-upload"
  access_type  = "AnyObjectWrite"
  time_expires = var.backup_link_expires
}
