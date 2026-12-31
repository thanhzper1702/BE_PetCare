CREATE TABLE support_conversations (
    id UUID PRIMARY KEY,
    customer_id UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_message_number BIGINT NOT NULL DEFAULT 0,
    last_customer_number BIGINT NOT NULL DEFAULT 0,
    last_support_number BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_support_inbox ON support_conversations(updated_at DESC, id DESC);

CREATE TABLE support_messages (
    conversation_id UUID NOT NULL REFERENCES support_conversations(id) ON DELETE CASCADE,
    message_number BIGINT NOT NULL,
    sender_id UUID REFERENCES users(id) ON DELETE SET NULL,
    sender_name VARCHAR(150) NOT NULL,
    sender_role VARCHAR(20) NOT NULL CHECK (sender_role IN ('CUSTOMER', 'STAFF', 'ADMIN')),
    body VARCHAR(2000) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    client_message_id UUID NOT NULL,
    PRIMARY KEY (conversation_id, message_number),
    UNIQUE (conversation_id, sender_id, client_message_id)
);

CREATE INDEX idx_support_message_sender ON support_messages(sender_id);

CREATE TABLE support_read_markers (
    conversation_id UUID NOT NULL REFERENCES support_conversations(id) ON DELETE CASCADE,
    reader_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    last_read_number BIGINT NOT NULL CHECK (last_read_number >= 0),
    PRIMARY KEY (conversation_id, reader_id)
);

CREATE INDEX idx_support_read_marker_reader ON support_read_markers(reader_id);
