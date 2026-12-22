terraform {
  required_version = ">= 1.6, < 2.0"

  required_providers {
    digitalocean = {
      source  = "digitalocean/digitalocean"
      version = "= 2.113.0"
    }
  }
}

provider "digitalocean" {}

resource "digitalocean_vpc" "gateflow" {
  name     = "${var.cluster_name}-vpc"
  region   = var.region
  ip_range = var.vpc_cidr
}

resource "digitalocean_kubernetes_cluster" "gateflow" {
  name          = var.cluster_name
  region        = var.region
  version       = var.kubernetes_version
  vpc_uuid      = digitalocean_vpc.gateflow.id
  auto_upgrade  = false
  surge_upgrade = true
  ha            = false

  control_plane_firewall {
    enabled           = true
    allowed_addresses = var.operator_cidrs
  }

  node_pool {
    name       = "gateflow-workers"
    size       = var.worker_size
    auto_scale = false
    node_count = var.worker_count
  }
}

output "cluster_id" {
  value = digitalocean_kubernetes_cluster.gateflow.id
}

output "api_endpoint" {
  value = digitalocean_kubernetes_cluster.gateflow.endpoint
}
