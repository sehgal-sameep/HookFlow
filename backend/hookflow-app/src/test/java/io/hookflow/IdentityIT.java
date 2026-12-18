package io.hookflow;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

class IdentityIT extends InfrastructureITSupport {
    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    private final HttpClient http = HttpClient.newHttpClient();

    record Account(String email, String password, String tenant, String user, String jwt) { }

    @Test
    void tenantIsolationAndIntegrationCredentialLifecycle() throws Exception {
        Account a = register();
        Account b = register();
        var key = call(201,"POST","/api-keys",a.jwt(),Map.of("name","publisher","expiresAt",Instant.now().plusSeconds(3600)));
        String id = key.get("id").asString();
        String token = key.get("apiKey").asString();
        assertEquals(a.tenant(), call(200,"GET","/identity",token,null).get("tenantId").asString());
        call(403,"GET","/api-keys",token,null);
        assertTrue(call(200,"GET","/api-keys",b.jwt(),null).isEmpty());
        call(404,"POST","/api-keys/"+id+"/rotate",b.jwt(),null);
        call(404,"DELETE","/api-keys/"+id,b.jwt(),null);
        var metadata = call(200,"GET","/api-keys",a.jwt(),null).get(0);
        assertFalse(metadata.has("apiKey"));
        String next = call(200,"POST","/api-keys/"+id+"/rotate",a.jwt(),null).get("apiKey").asString();
        call(401,"GET","/identity",token,null);
        call(200,"GET","/identity",next,null);
        db.update("UPDATE hookflow.api_keys SET expires_at=now() WHERE id=?",UUID.fromString(id));
        call(401,"GET","/identity",next,null);
        call(404,"POST","/api-keys/"+id+"/rotate",a.jwt(),null);
        var another = call(201,"POST","/api-keys",a.jwt(),Map.of("name","key","expiresAt",Instant.now().plusSeconds(60)));
        call(204,"DELETE","/api-keys/"+another.get("id").asString(),a.jwt(),null);
        call(401,"GET","/identity",another.get("apiKey").asString(),null);
    }

    @Test
    void membershipAndSuspensionAreCheckedOnEveryRequest() throws Exception {
        Account admin = register();
        Account developer = register();
        var credentials = Map.of("email",developer.email(),"password",developer.password(),"tenantId",admin.tenant());
        call(401,"POST","/auth/login",null,credentials);
        call(201,"POST","/members",admin.jwt(),Map.of("userId",developer.user(),"role","DEVELOPER"));
        String jwt = call(200,"POST","/auth/login",null,credentials).get("accessToken").asString();
        assertEquals("DEVELOPER",call(200,"GET","/identity",jwt,null).get("role").asString());
        call(403,"GET","/api-keys",jwt,null);
        call(401,"GET","/identity",null,null);
        call(401,"GET","/identity","invalid",null);
        call(403,"PUT","/platform/tenants/"+admin.tenant()+"/status",developer.jwt(),Map.of("active",false));
        db.update("DELETE FROM hookflow.memberships WHERE tenant_id=? AND user_id=?",
                UUID.fromString(admin.tenant()),UUID.fromString(developer.user()));
        call(401,"GET","/identity",jwt,null);
        db.update("UPDATE hookflow.users SET platform_admin=true WHERE id=?",UUID.fromString(developer.user()));
        call(204,"PUT","/platform/tenants/"+admin.tenant()+"/status",developer.jwt(),Map.of("active",false));
        call(401,"GET","/identity",admin.jwt(),null);
        call(204,"PUT","/platform/tenants/"+admin.tenant()+"/status",developer.jwt(),Map.of("active",true));
        call(200,"GET","/identity",admin.jwt(),null);
    }

    @Test
    void invalidAndDuplicateRegistrationsLeaveNoPartialTenant() throws Exception {
        Account existing = register();
        int before = db.queryForObject("SELECT count(*) FROM hookflow.tenants",Integer.class);
        call(409,"POST","/auth/register",null,Map.of("tenantName","new","email",existing.email(),"password",existing.password()));
        call(400,"POST","/auth/register",null,Map.of("tenantName","new","email","bad","password","short"));
        call(401,"POST","/auth/login",null,Map.of("tenantId",existing.tenant(),"email",existing.email(),"password","wrong"));
        assertEquals(before, db.queryForObject("SELECT count(*) FROM hookflow.tenants",Integer.class));
    }

    private Account register() throws Exception {
        String email = UUID.randomUUID()+"@example.test";
        String password = UUID.randomUUID().toString();
        var registration = call(201,"POST","/auth/register",null,Map.of("tenantName","team","email",email,"password",password));
        return new Account(email,password,registration.get("tenantId").asString(),
                registration.get("userId").asString(),registration.get("accessToken").asString());
    }

    private JsonNode call(int expected, String method, String path, String token, Object body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(15));
        if (token != null) request.header("Authorization","Bearer "+token);
        if (body != null) request.header("Content-Type","application/json");
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        var response = http.send(request.build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(expected,response.statusCode(),method+" "+path);
        return response.body().isBlank() ? null : json.readTree(response.body());
    }
}
