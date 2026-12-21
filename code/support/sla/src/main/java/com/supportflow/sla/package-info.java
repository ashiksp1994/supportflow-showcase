/**
 * SLA deadlines (requirements SL-1..SL-4): policies per priority, one timer per ticket and target,
 * pause while waiting on the customer, warnings at 80% and breaches. Learns about tickets only from
 * their events, so it can be switched off or replaced without touching the tickets module.
 */
@NullMarked
package com.supportflow.sla;

import org.jspecify.annotations.NullMarked;
