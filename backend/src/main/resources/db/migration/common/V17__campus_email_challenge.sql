alter table auth_application add column email_code_digest varchar(64);
alter table auth_application add column email_code_expires_at timestamp;
alter table auth_application add column email_code_attempts integer default 0 not null;
alter table auth_application add column email_verified_at timestamp;

create table campus_email_send (
    user_id varchar(255) not null references user_account(id),
    sent_at timestamp not null,
    primary key(user_id, sent_at)
);

-- Pre-upgrade manual applications have no proof of mailbox ownership.
insert into state_transition_log(entity_type, entity_id, previous_state, next_state, actor_id, reason)
select 'AUTH_APPLICATION', id, 'MANUAL', 'UNAVAILABLE', 'SYSTEM', '请先完成校园邮箱验证码核对'
from auth_application where stage = 'MANUAL';
update auth_application set stage='UNAVAILABLE', source='IF01', email=null,
    unavailable_since=current_timestamp where stage='MANUAL';
