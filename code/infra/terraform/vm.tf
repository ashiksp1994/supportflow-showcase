data "oci_identity_availability_domains" "all" {
  compartment_id = var.tenancy_ocid
}

data "oci_core_images" "ubuntu" { # newest Ubuntu 24.04 build for the ARM shape
  compartment_id           = var.tenancy_ocid
  operating_system         = "Canonical Ubuntu"
  operating_system_version = "24.04"
  shape                    = "VM.Standard.A1.Flex"
  sort_by                  = "TIMECREATED"
  sort_order               = "DESC"
}

resource "oci_core_instance" "app" {
  compartment_id      = var.tenancy_ocid
  availability_domain = data.oci_identity_availability_domains.all.availability_domains[var.availability_domain].name
  display_name        = "supportflow"
  shape               = "VM.Standard.A1.Flex"

  shape_config {
    ocpus         = var.ocpus
    memory_in_gbs = var.memory_gb
  }

  source_details {
    source_type             = "image"
    source_id               = data.oci_core_images.ubuntu.images[0].id
    boot_volume_size_in_gbs = 100 # Always Free: 200 GB of block storage in total
  }

  create_vnic_details {
    subnet_id        = oci_core_subnet.public.id
    assign_public_ip = true
  }

  metadata = {
    ssh_authorized_keys = join("\n", var.ssh_public_keys)
    user_data           = base64encode(file("${path.module}/cloud-init.yaml"))
  }

  lifecycle {
    # Both would REPLACE the VM (and its data): a newer Ubuntu image, or an edited cloud-init (it only runs at
    # first boot anyway). Change the VM itself over SSH instead.
    ignore_changes = [source_details[0].source_id, metadata["user_data"]]
  }
}

# Point the DuckDNS name at the VM whenever its public IP changes.
resource "terraform_data" "duckdns" {
  triggers_replace = [oci_core_instance.app.public_ip]

  provisioner "local-exec" {
    command = "curl -fsS \"https://www.duckdns.org/update?domains=$DOMAIN&token=$TOKEN&ip=$IP\" | grep -qx OK"
    environment = {
      DOMAIN = var.duckdns_subdomain
      TOKEN  = var.duckdns_token
      IP     = oci_core_instance.app.public_ip
    }
  }
}
