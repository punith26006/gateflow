variable "cluster_name" {
  description = "Name of the dedicated GateFlow cluster"
  type        = string
  default     = "gateflow"
}

variable "region" {
  description = "Account-approved DigitalOcean region slug"
  type        = string
}

variable "kubernetes_version" {
  description = "Exact supported DOKS version slug checked in the account after billing approval"
  type        = string
}

variable "vpc_cidr" {
  description = "Non-overlapping private worker network"
  type        = string
  default     = "10.138.10.0/24"
  validation {
    condition     = can(cidrnetmask(var.vpc_cidr))
    error_message = "Choose an IPv4 CIDR reserved for this VPC."
  }
}

variable "operator_cidrs" {
  description = "Trusted static IPv4 operator CIDRs allowed to reach the Kubernetes API"
  type        = list(string)
  validation {
    condition = length(var.operator_cidrs) > 0 && alltrue([
      for item in var.operator_cidrs : can(cidrnetmask(item)) && try(tonumber(split("/", item)[1]) >= 24, false)
    ])
    error_message = "Specify at least one trusted IPv4 CIDR with prefix /24 through /32."
  }
}

variable "worker_size" {
  description = "Exact worker size and billing SKU approved for this account"
  type        = string
}

variable "worker_count" {
  description = "Fixed worker count to bound compute usage independently of pod HPA"
  type        = number
  validation {
    condition     = var.worker_count >= 1 && var.worker_count <= 3 && floor(var.worker_count) == var.worker_count
    error_message = "Select an integer worker count between 1 and 3 after billing approval."
  }
}
