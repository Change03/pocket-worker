import { bearer, check, digest, failure, open, UUID } from "./common.js";
import actionSpec from "../openapi.yaml";
import { accessCookie, readCookie, sameOrigin } from "./browser-session.js";
export { OwnerRelay } from "./owner-relay.js";
export { Registry } from "./registry.js";

export default {
  async fetch(request, env, ctx) {
    try {
      const path = new URL(request.url).pathname;
      if (request.method === "GET" && path === "/openapi.yaml") {
        const sourceOrigin = actionSpec.match(/^\s*-\s+url:\s*(https:\/\/[^\s]+)\s*$/m)[1];
        return new Response(actionSpec.replaceAll(sourceOrigin, new URL(request.url).origin),
          {headers:{"Content-Type":"application/yaml; charset=utf-8","Cache-Control":"public, max-age=300"}});
      }
      check(env.RELAY_SIGNING_KEY?.length >= 32,503,"AUTH_NOT_CONFIGURED");
      const headers = new Headers(request.headers);
      for (const k of ["X-Device", "X-Generation", "X-Expires", "X-Peer"]) headers.delete(k);
      if (!headers.has("Authorization") && (path.startsWith("/v1/") || path === "/status" || path === "/controller/pairings/claim")) {
        const token = readCookie(request, accessCookie);
        if (token) {
          if (request.method !== "GET" || headers.get("Upgrade")) sameOrigin(request);
          headers.set("Authorization", "Bearer " + token);
          request = new Request(request, { headers });
        }
      }
      if (path === "/admin/usage" && request.method === "GET") {
        check(env.USAGE_ADMIN_KEY?.length >= 32 && await digest(bearer(request)) === await digest(env.USAGE_ADMIN_KEY), 403, "ADMIN_ONLY");
        return env.REGISTRY.getByName("registration").fetch(request);
      }
      if (path.startsWith("/oauth/") || path.startsWith("/web/") || path.startsWith("/device/") || path === "/setup/gpt" || path === "/controller/pairings/claim") {
        headers.set("X-Peer", request.headers.get("CF-Connecting-IP") || "local");
        return env.REGISTRY.getByName("registration").fetch(new Request(request, { headers }));
      }
      const [, version, group, item, action, interaction, ...rest] = path.split("/");
      check((version === "v1" && !rest.length) || path === "/status", 404, "NOT_FOUND");
      let claims;
      if (path === "/v1/worker/socket" || (path === "/status" && headers.get("X-Pocket-Role") === "worker")) {
        check(request.method === "GET" && (path === "/status" || request.headers.get("Upgrade")?.toLowerCase() === "websocket"), 426, "UPGRADE_REQUIRED");
        claims = await open(env, "worker", bearer(request));
        headers.set("X-Device", claims.deviceId);
        headers.set("X-Generation", claims.generation);
        headers.set("X-Expires", String(claims.exp));
      } else {
        claims = await open(env, "controller", bearer(request));
        let scope;
        if (path === "/status" && request.method === "GET") {
          check(claims.scopes.includes("devices.read"),403,"SCOPE");
          scope = "commands.read";
        }
        if (path === "/v1/controller/socket" && request.method === "GET") {
          check(request.headers.get("Upgrade")?.toLowerCase() === "websocket", 426, "UPGRADE_REQUIRED");
          scope = "commands.read";
          headers.set("X-Expires", String(claims.exp));
        }
        if (path === "/v1/usage" && request.method === "GET") scope = "commands.read";
        if (group === "devices" && !action && !interaction) {
          if (!item && request.method === "GET") scope = "devices.read";
          if (UUID.test(item) && request.method === "DELETE") scope = "commands.write";
        }
        if (group === "commands") {
          if (!item && request.method === "POST") scope = "commands.write";
          if (UUID.test(item) && !action && request.method === "GET") scope = "commands.read";
          if (UUID.test(item) && request.method === "POST") {
            if ((action === "cancel" && !interaction) || (action === "questions" && UUID.test(interaction))) scope = "commands.write";
            if (action === "approvals" && UUID.test(interaction)) scope = "approvals.write";
          }
        }
        check(scope, 404, "NOT_FOUND");
        check(claims.scopes.includes(scope), 403, "SCOPE");
      }
      headers.delete("Authorization");
      headers.delete("Cookie");
      return env.OWNERS.getByName(claims.owner).fetch(new Request(request, { headers }));
    } catch (e) {
      ctx.waitUntil(env.REGISTRY.getByName("registration").fetch("https://relay.internal/internal/count-rejected"));
      return failure(e);
    }
  },
};
