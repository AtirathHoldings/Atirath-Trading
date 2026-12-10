-- Default Admin Account (admin@atirathgroup.com / Admin@123)
INSERT INTO admin_accounts (admin_id, email, password_hash, admin_name, admin_status, created_at, updated_at)
OVERRIDING SYSTEM VALUE
VALUES (1, 'admin@atirathgroup.com', '$2a$12$xQ0lE6XhE2d1iNf7G/qC5u5tBwV.N7S5m.y1Wb5b6g7c8d9e0f1g2', 'System Administrator', 'ACTIVE', NOW(), NOW())
ON CONFLICT (email) DO NOTHING;

-- Initial Seed for Admin Approval Workflows
INSERT INTO public.admin_approval_workflows (workflow_code, workflow_name, module, trigger_condition, required_role, min_approvals, is_active)
VALUES
('WF-TRADE-HIGH-VAL', 'High Value Trade Clearance (> 10 Lakhs)', 'OPERATIONS', 'TRADE_VALUE > 1000000', 'ROLE_ADMIN', 1, true),
('WF-KYC-CORPORATE', 'Corporate KYC Secondary Verification', 'COMPLIANCE', 'ENTITY_TYPE == CORPORATE', 'ROLE_ADMIN', 1, true)
ON CONFLICT (workflow_code) DO NOTHING;
