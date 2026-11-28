ALTER TABLE report_ticket ADD COLUMN reported_item_title varchar(40);
UPDATE report_ticket SET reported_item_title = (SELECT i.title FROM item i WHERE i.id = report_ticket.reported_item_id)
WHERE reported_item_id IS NOT NULL;
