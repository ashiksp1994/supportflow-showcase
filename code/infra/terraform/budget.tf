# The account is Pay As You Go: Always Free resources cost nothing, but anything beyond them is billed, and the
# service limits are far above the free amounts. This budget emails as soon as ANY money is spent, so a mistake
# (a bigger VM, a paid shape, extra storage) shows up within hours, not on the monthly invoice.
# Amounts are in the account's billing currency.
resource "oci_budget_budget" "free_tier_guard" {
  compartment_id = var.tenancy_ocid
  display_name   = "supportflow-free-tier-guard"
  description    = "Everything should be Always Free: any spend is a mistake to look at"
  amount         = 1
  reset_period   = "MONTHLY"
  target_type    = "COMPARTMENT"
  targets        = [var.tenancy_ocid] # the whole tenancy
}

resource "oci_budget_alert_rule" "any_spend" {
  budget_id      = oci_budget_budget.free_tier_guard.id
  display_name   = "any-actual-spend"
  type           = "ACTUAL"
  threshold_type = "PERCENTAGE"
  threshold      = 1 # 1% of 1 = the first cent actually spent
  recipients     = var.budget_alert_email
  message        = "SupportFlow: Oracle Cloud is charging money. Everything should be Always Free: check Cost Analysis."
}

resource "oci_budget_alert_rule" "forecast" {
  budget_id      = oci_budget_budget.free_tier_guard.id
  display_name   = "forecast-over-budget"
  type           = "FORECAST"
  threshold_type = "PERCENTAGE"
  threshold      = 100 # this month's spend is on track to pass the budget
  recipients     = var.budget_alert_email
  message        = "SupportFlow: Oracle Cloud forecasts charges this month. Check Cost Analysis."
}
