UPDATE outbound_request AS o
SET payload = jsonb_set(
    CASE WHEN r.payment_method = 'CARD' AND o.payload ->> 'template' IN ('M-00003', 'RESERVATION_CONFIRMED')
         THEN jsonb_set(o.payload, '{template}', '"M-00004"'::jsonb)
         ELSE o.payload END,
    '{taxAmount}', to_jsonb(r.tax_amount))
FROM reservation AS r
WHERE o.request_type = 'MAIL'
  AND o.payload ->> 'template' IN ('M-00003', 'M-00004', 'RESERVATION_CONFIRMED')
  AND NOT (o.payload ? 'taxAmount')
  AND o.payload ->> 'reservationNo' = r.reservation_no;
