alter table user_account alter column student_id type varchar(1024);
alter table user_account alter column real_name type varchar(2048);
alter table user_account alter column phone type varchar(2048);
alter table user_account alter column email type varchar(2048);
alter table user_account add column usual_delivery_place varchar(100);
alter table user_account add column student_index varchar(64);
alter table user_account add constraint uk_student_index unique(student_index);
alter table user_account add column verification_status varchar(40) default 'UNVERIFIED' not null;
alter table user_account add column verification_source varchar(40);
update user_account set account_status='UNVERIFIED' where account_status='ACTIVE';
create table auth_application (
 id varchar(255) primary key, user_id varchar(255) not null references user_account(id),
 stage varchar(40) not null, source varchar(40) not null, email varchar(1024), failures integer not null,
 attempt integer not null, unavailable_since timestamp, submitted_at timestamp not null, last_attempt_at timestamp not null
);
create index ix_application_user on auth_application(user_id, submitted_at);
create index ix_application_stage on auth_application(stage, last_attempt_at);
