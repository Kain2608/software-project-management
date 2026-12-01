package com.smartelectronicsupermarket.returns;

import java.util.List;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.ResourceNotFoundException;
import com.smartelectronicsupermarket.common.web.TrustedActorAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping(ReturnCases.ROOT)
@Profile("postgresql & returns-lab & !local-demo")
@ConditionalOnProperty(name="sasms.features.returns-api.enabled", havingValue="true")
class ReturnCases {
    static final String ROOT = "/api/v1/returns";
    private static final String SELECT = """
            SELECT jsonb_build_object(
              'id',r.id,'code',r.code,'orderId',o.id,'orderCode',o.code,'storeId',o.store_id,
              'status',r.status,'revision',r.revision,'remedy',r.remedy,'reason',r.reason,
              'evidenceRef',r.evidence_ref,'decisionReason',r.decision_reason,'handoverAt',r.handover_at,
              'createdAt',r.created_at,'serial',d.serial,'deviceStatus',d.status,'amount',i.refund_amount,
              'replacementSerial',replacement.serial,'refund',refund.info,
              'canIntake',returns_api.allowed(a.id,o.store_id,'returns.intake'),
              'canInspect',returns_api.allowed(a.id,o.store_id,'returns.inspect'),
              'canDecide',returns_api.allowed(a.id,o.store_id,'sales.approve') AND r.requested_by<>a.id,
              'canExchange',returns_api.allowed(a.id,o.store_id,'sales.approve'),
              'canRefund',returns_api.allowed(a.id,o.store_id,'payments.refund')
            ) AS entry
            FROM (SELECT CAST(? AS uuid) AS id) a
            JOIN sasms.returns r ON r.request_key IS NOT NULL
            JOIN sasms.sales_orders o ON o.id=r.order_id
            JOIN sasms.return_items i ON i.return_id=r.id
            JOIN sasms.devices d ON d.id=i.device_id
            LEFT JOIN sasms.devices replacement ON replacement.id=r.replacement_device_id
            LEFT JOIN LATERAL (
              SELECT jsonb_build_object('id',f.id,'status',f.status,'amount',f.amount,'method',f.method,
                'resolvedAt',f.resolved_at,'simulation',true) AS info
              FROM returns_api.refunds f WHERE f.return_id=r.id ORDER BY f.created_at DESC,f.id DESC LIMIT 1
            ) refund ON TRUE
            WHERE returns_api.can_read(a.id,o.store_id)
            """;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final boolean sandboxEnabled;

    ReturnCases(JdbcTemplate jdbc,ObjectMapper json,Environment environment,
            @Value("${sasms.features.returns-sandbox.enabled:false}") boolean sandboxEnabled) {
        ReturnsSandbox.requireLab(environment);
        this.jdbc=jdbc;
        this.json=json;
        this.sandboxEnabled=sandboxEnabled;
    }

    @GetMapping
    ResponseEntity<List<JsonNode>> list(Authentication auth,@RequestParam UUID store,
            @RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String status,
            @RequestParam(defaultValue="0") int offset) {
        UUID actor=TrustedActorAccess.actorId(auth);
        if (q.length()>100 || status.length()>24 || offset<0 || offset>10000) {
            throw new IllegalArgumentException("Invalid return filters");
        }
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT returns_api.can_read(?,?)",Boolean.class,actor,store))) {
            throw new org.springframework.security.access.AccessDeniedException("Returns scope required");
        }
        return noStore(jdbc.query(SELECT + """
                AND o.store_id=? AND (?='' OR r.status=?)
                AND (position(lower(?) IN lower(r.code || ' ' || o.code || ' ' || d.serial))>0 OR ?='')
                ORDER BY r.created_at DESC,r.id DESC LIMIT 50 OFFSET ?
                """,(rs,i)->json.readTree(rs.getString(1)),actor,store,status,status,q,q,offset));
    }

    @GetMapping("/{id}")
    @Transactional(readOnly=true)
    ResponseEntity<JsonNode> detail(Authentication auth,@PathVariable UUID id) {
        UUID actor=TrustedActorAccess.actorId(auth);
        var row=jdbc.query(SELECT+" AND r.id=?",(rs,i)->json.readTree(rs.getString(1)),actor,id)
                .stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Return not found"));
        List<JsonNode> history=jdbc.query("""
                SELECT jsonb_build_object('action',l.action,'at',l.created_at,'actorName',u.full_name,'metadata',l.metadata)
                FROM sasms.audit_logs l JOIN sasms.returns r ON r.id=l.entity_id
                JOIN sasms.sales_orders o ON o.id=r.order_id JOIN sasms.users u ON u.id=l.actor_id
                WHERE r.id=? AND l.entity_type='return' AND l.action LIKE 'returns.%'
                  AND returns_api.can_read(?,o.store_id)
                ORDER BY l.created_at,l.id
                """,(rs,i)->json.readTree(rs.getString(1)),id,actor);
        return noStore(json.valueToTree(new Detail(row,history)));
    }

    @GetMapping("/eligibility")
    ResponseEntity<JsonNode> eligibility(Authentication auth,@RequestParam String order,@RequestParam String identifier) {
        UUID actor=TrustedActorAccess.actorId(auth);
        if (order.isBlank() || order.length()>100) throw new IllegalArgumentException("Invalid order code");
        UUID orderId=jdbc.query("""
                SELECT o.id FROM sasms.sales_orders o WHERE (o.id::text=? OR o.code=?)
                AND returns_api.allowed(?,o.store_id,'returns.intake') ORDER BY o.id LIMIT 2
                """,(rs,i)->rs.getObject(1,UUID.class),order.strip(),order.strip(),actor)
                .stream().reduce((left,right)->{throw new ResourceNotFoundException("Order not found");})
                .orElseThrow(()->new ResourceNotFoundException("Order not found"));
        String answer=jdbc.queryForObject("SELECT returns_api.eligibility(?,?,?)::text",String.class,
                actor,orderId,identifier(identifier));
        return noStore(json.valueToTree(new Eligibility(orderId,json.readTree(answer))));
    }

    @PostMapping
    ResponseEntity<Reference> intake(Authentication auth,@RequestHeader("Idempotency-Key") UUID key,
            @RequestBody Intake input) {
        return noStore(new Reference(jdbc.queryForObject("SELECT returns_api.intake(?,?,?,?,?,?,?,?,?,?)",UUID.class,
                TrustedActorAccess.actorId(auth),input.orderId(),identifier(input.identifier()),key,input.remedy(),
                input.reason(),input.condition(),input.evidenceRef(),input.technicalFault(),input.userDamage())));
    }

    @PostMapping("/{id}/decision")
    ResponseEntity<Void> decision(Authentication auth,@PathVariable UUID id,@RequestBody Decision input) {
        jdbc.queryForList("SELECT returns_api.decide(?,?,?,?,?)",
                TrustedActorAccess.actorId(auth),id,input.revision(),input.approve(),input.note());
        return noContent();
    }

    @PostMapping("/{id}/inspection")
    ResponseEntity<Void> inspect(Authentication auth,@PathVariable UUID id,@RequestBody Inspection input) {
        jdbc.queryForList("SELECT returns_api.inspect(?,?,?,?,?,?)",
                TrustedActorAccess.actorId(auth),id,input.revision(),input.technicalFault(),input.note(),input.evidenceRef());
        return noContent();
    }

    @PostMapping("/{id}/exchange")
    ResponseEntity<Reference> exchange(Authentication auth,@PathVariable UUID id,@RequestBody Exchange input) {
        return noStore(new Reference(jdbc.queryForObject("SELECT returns_api.exchange(?,?,?,?)",UUID.class,
                TrustedActorAccess.actorId(auth),id,input.revision(),identifier(input.replacementSerial()))));
    }

    @PostMapping("/{id}/refunds")
    ResponseEntity<Reference> refund(Authentication auth,@PathVariable UUID id,
            @RequestHeader("Idempotency-Key") UUID key,@RequestBody Revision input) {
        if (!sandboxEnabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Refund sandbox disabled");
        return noStore(new Reference(jdbc.queryForObject("SELECT returns_api.start_refund(?,?,?,?)",UUID.class,
                TrustedActorAccess.actorId(auth),id,input.revision(),key)));
    }

    private static String identifier(String value) {
        if (value == null || value.isBlank() || value.length()>128 || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid device identifier");
        }
        return value.strip();
    }

    private static <T> ResponseEntity<T> noStore(T value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }

    private static ResponseEntity<Void> noContent() {
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    record Intake(UUID orderId,String identifier,String remedy,String reason,String condition,String evidenceRef,
                  Boolean technicalFault,Boolean userDamage) {}
    record Decision(Integer revision,Boolean approve,String note) {}
    record Inspection(Integer revision,Boolean technicalFault,String note,String evidenceRef) {}
    record Exchange(Integer revision,String replacementSerial) {}
    record Revision(Integer revision) {}
    record Reference(UUID id) {}
    record Eligibility(UUID orderId,JsonNode result) {}
    record Detail(JsonNode item,List<JsonNode> history) {}
}
