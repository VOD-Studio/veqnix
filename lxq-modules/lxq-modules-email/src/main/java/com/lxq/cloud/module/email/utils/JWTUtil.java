package com.lxq.cloud.module.email.utils;

import lombok.extern.slf4j.Slf4j;
import net.i2p.crypto.eddsa.EdDSAEngine;
import net.i2p.crypto.eddsa.EdDSAPrivateKey;
import net.i2p.crypto.eddsa.spec.EdDSANamedCurveTable;
import net.i2p.crypto.eddsa.spec.EdDSAParameterSpec;
import net.i2p.crypto.eddsa.spec.EdDSAPrivateKeySpec;
import org.bouncycastle.asn1.ASN1OctetString;
import org.bouncycastle.asn1.edec.EdECObjectIdentifiers;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.Signature;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Base64;

/**
 * 和风天气 API 的 EdDSA JWT 生成工具（密钥与身份标识从环境变量注入）
 *
 * @author lxq
 */
@Slf4j
@Component
public class JWTUtil {

    @Autowired(required = false)
    private SiteIntegrationConfigProvider integrationConfig;

    @Value("${weather.hf.private-key:}")
    private String privateKeyPem;

    @Value("${weather.hf.kid:}")
    private String kid;

    @Value("${weather.hf.sub:}")
    private String sub;

    public String getJwt() throws Exception {
        String effectiveKey = integrationConfig == null
                ? privateKeyPem
                : integrationConfig.getOrDefault(SiteIntegrationKeys.WEATHER_HF_PRIVATE_KEY, privateKeyPem);
        String effectiveKid = integrationConfig == null
                ? kid
                : integrationConfig.getOrDefault(SiteIntegrationKeys.WEATHER_HF_KID, kid);
        String effectiveSub = integrationConfig == null
                ? sub
                : integrationConfig.getOrDefault(SiteIntegrationKeys.WEATHER_HF_SUB, sub);

        if (effectiveKey == null || effectiveKey.isBlank()
                || effectiveKid == null || effectiveKid.isBlank()
                || effectiveSub == null || effectiveSub.isBlank()) {
            throw new IllegalStateException(
                    "和风天气凭据未配置，请在「系统管理 → 站点与集成配置」或环境变量设置 WEATHER_HF_PRIVATE_KEY、WEATHER_HF_KID 和 WEATHER_HF_SUB");
        }
        String cleanKid = effectiveKid.trim();
        String cleanSub = effectiveSub.trim();
        if (!cleanKid.matches("[A-Za-z0-9_-]{1,64}") || !cleanSub.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("和风天气 WEATHER_HF_KID 或 WEATHER_HF_SUB 格式非法");
        }

        // Remove PEM headers, escaped newlines (from .env), and whitespace
        String privateKeyString = effectiveKey
                .replace("\\n", "\n")
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");

        // Decode Base64 to get PKCS#8 bytes
        byte[] pkcs8Bytes = Base64.getDecoder().decode(privateKeyString);

        // Parse PKCS#8 to extract the raw Ed25519 private key (seed)
        PrivateKeyInfo privateKeyInfo = PrivateKeyInfo.getInstance(pkcs8Bytes);

        // Check if the key is Ed25519
        AlgorithmIdentifier algId = privateKeyInfo.getPrivateKeyAlgorithm();
        if (!algId.getAlgorithm().equals(EdECObjectIdentifiers.id_Ed25519)) {
            throw new IllegalArgumentException("Not an Ed25519 private key");
        }

        // The private key is stored as an OCTET STRING (ASN.1)
        ASN1OctetString octetString = (ASN1OctetString) privateKeyInfo.parsePrivateKey();
        byte[] seed = octetString.getOctets(); // This is the raw 32-byte seed

        // Create EdDSAPrivateKey from the seed
        EdDSAParameterSpec spec = EdDSANamedCurveTable.getByName(EdDSANamedCurveTable.ED_25519);
        EdDSAPrivateKeySpec privateKeySpec = new EdDSAPrivateKeySpec(seed, spec);
        EdDSAPrivateKey privateKey = new EdDSAPrivateKey(privateKeySpec);

        // Header
        String headerJson = "{\"alg\": \"EdDSA\", \"kid\": \"" + cleanKid + "\"}";

        // Payload
        long iat = ZonedDateTime.now(ZoneOffset.UTC).toEpochSecond() - 30;
        long exp = iat + 900;
        String payloadJson = "{\"sub\": \"" + cleanSub + "\", \"iat\": " + iat + ", \"exp\": " + exp + "}";

        // Base64url encode header + payload
        String headerEncoded = Base64.getUrlEncoder().encodeToString(headerJson.getBytes(StandardCharsets.UTF_8));
        String payloadEncoded = Base64.getUrlEncoder().encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        String data = headerEncoded + "." + payloadEncoded;

        // Sign the data
        Signature s = new EdDSAEngine(MessageDigest.getInstance(spec.getHashAlgorithm()));
        s.initSign(privateKey);
        s.update(data.getBytes(StandardCharsets.UTF_8));
        byte[] signature = s.sign();

        // Base64url encode the signature
        String signatureString = Base64.getUrlEncoder().encodeToString(signature);

        // Print the final JWT
        String jwt = data + "." + signatureString;
        return jwt;
    }

}
