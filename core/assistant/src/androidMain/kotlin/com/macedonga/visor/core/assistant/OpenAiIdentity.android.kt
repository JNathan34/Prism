// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.core.assistant

import java.math.BigInteger
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** OpenAI's published OIDC provider metadata specifies this JWKS endpoint and RS256 for ID tokens.
 * Only fetch the issuer's keys, never a URL named by an unverified token. */
object OpenAiIdentity {
    private const val KEYS = "https://auth.openai.com/.well-known/jwks.json"

    suspend fun verify(token: String) = withContext(Dispatchers.IO) {
        val keys = http(KEYS, mapOf("Accept" to "application/json"), null, 5000, 9000, followRedirects = false)
        check(keys.code == 200) { "OpenAI sign-in keys unavailable" }
        verifySignature(token, keys.text)
    }

    fun verifySignature(token: String, jwks: String) {
        val parts = token.split('.')
        require(parts.size == 3 && parts.none(String::isBlank))
        val decode = Base64.getUrlDecoder()
        val header = JSONObject(String(decode.decode(parts[0]), Charsets.UTF_8))
        val id = header.getString("kid")
        require(id.isNotBlank() && header.getString("alg") == "RS256" && !header.has("crit"))
        val info = JSONObject(jwks).getJSONArray("keys").objects().single {
            it.optString("kid") == id && it.optString("kty") == "RSA" &&
                it.optString("use", "sig") == "sig" && it.optString("alg", "RS256") == "RS256"
        }
        val spec = RSAPublicKeySpec(
            BigInteger(1, decode.decode(info.getString("n"))),
            BigInteger(1, decode.decode(info.getString("e"))),
        )
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(spec)
        val verifier = Signature.getInstance("SHA256withRSA")
        verifier.initVerify(publicKey)
        verifier.update((parts[0] + "." + parts[1]).toByteArray(Charsets.US_ASCII))
        check(verifier.verify(decode.decode(parts[2]))) { "Could not validate the account" }
    }
}
