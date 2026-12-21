/**
 * Tickets and their conversations (public replies + internal notes) and attachments.
 * Product module: SupportFlow-specific, built on the generic platform modules.
 * Conversations live here rather than in their own module because they change together with tickets
 * and share their access rules; split them out if a second channel (e.g. live chat) needs them.
 */
@NullMarked
package com.supportflow.tickets;

import org.jspecify.annotations.NullMarked;
