ALTER TABLE support_conversations ADD COLUMN assigned_to UUID REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE support_conversations ADD COLUMN assigned_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE support_conversations ADD COLUMN last_reply_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE support_conversations ADD COLUMN resolved_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE support_conversations ADD COLUMN assignment_version BIGINT NOT NULL DEFAULT 0;

-- Existing conversations retain their full history and remain available to claim.
ALTER TABLE support_conversations ADD COLUMN handoff_pending BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX idx_support_owner ON support_conversations(assigned_to, resolved_at, updated_at);
CREATE TABLE support_conversation_events (
    conversation_id UUID NOT NULL REFERENCES support_conversations(id) ON DELETE CASCADE,
    assignment_version BIGINT NOT NULL,
    action VARCHAR(20) NOT NULL,
    actor_id UUID REFERENCES users(id) ON DELETE SET NULL,
    assignee_id UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (conversation_id, assignment_version)
);
