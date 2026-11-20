CREATE TABLE sale_exchanges (
    id UUID PRIMARY KEY,
    request_hash VARCHAR(64) NOT NULL,
    original_sale_id UUID NOT NULL REFERENCES sales(id),
    return_id UUID NOT NULL UNIQUE REFERENCES returns(id),
    replacement_sale_id UUID NOT NULL UNIQUE REFERENCES sales(id),
    refund NUMERIC(14,2) NOT NULL,
    replacement_total NUMERIC(14,2) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CHECK (original_sale_id <> replacement_sale_id)
);
CREATE INDEX ix_sale_exchanges_original ON sale_exchanges (original_sale_id);
