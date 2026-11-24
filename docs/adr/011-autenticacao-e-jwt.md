# ADR-011 — Autenticação e JWT

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** como o token do painel e o passe entre painéis são emitidos e conferidos.

## Contexto

O token do painel (JWT HS256) é assinado e conferido à mão em `nucleo/ServicoDeToken`; o Spring Security está só como
moldura (`permitAll` em tudo) e autenticação e autorização moram num `HandlerInterceptor`
([nucleo #35](../auditoria/nucleo.md)). O passe entre painéis é outro JWT feito à mão, "byte a byte o do PyJWT 2.15.1"
([sessao #1](../auditoria/sessao.md)); quem o consome é o outro painel, que também é o Java desde o fim da migração. A
claims da sessão é um `JsonNode` num record público usado por 4 módulos ([nucleo #34](../auditoria/nucleo.md)).
`spring-boot-starter-security-oauth2-resource-server` já está no `pom.xml:43`, o que traz o Nimbus
(`NimbusJwtEncoder`/`NimbusJwtDecoder`).

O que é garantia e não pode mudar: algoritmo fixo HS256, versão da sessão (`v`) conferida no banco, teto de 7 dias,
regras de recusa do passe (assinatura, `alg`, `exp`, reuso), rota sem `@ExigePermissao` responde 403, a subida falha com
rota fora do catálogo ([nucleo, garantias 6/8](../auditoria/nucleo.md)), segredo nunca no log (garantia 5).

## Opções

1. **Nimbus para emitir e conferir o token e o passe**, mantendo o interceptor.
   - Prós: tira o HMAC e o base64url à mão; sem biblioteca nova; risco contido (só a camada do token).
   - Contras: conferir que os tokens emitidos antes do deploy continuam válidos (a assinatura é sobre os bytes
     recebidos, então sim, mas precisa de teste) e que as regras próprias do passe continuam.
2. **Nimbus + trocar o interceptor por filtro do Spring Security** (`AuthenticationEntryPoint`/`AccessDeniedHandler`
   escrevendo `{"detail"}`).
   - Prós: o padrão do Spring.
   - Contras: muda a ordem de autenticação, validação e auditoria das escritas; risco alto nas garantias 6 e 8 e no
     formato dos 401/403 de borda.
3. **Manter tudo à mão.** Contras: mantém a cópia do PyJWT sem ninguém que a observe.

## Recomendação

**Opção 1:** Nimbus para o token e o passe, com `record Claims(sub, iat, exp, login, v)` no lugar do `JsonNode`. O
interceptor fica. Trocar o interceptor por Spring Security é opção posterior, com ADR própria, **não recomendada agora**.

## Consequências

- **Spec 23** (base, fatia `base.seguranca`): `ServicoDeToken` passa ao Nimbus; teste prova que um token emitido pela
  versão anterior continua válido e que os casos de token forjado continuam recusados.
- **Spec 27** (`sessao`): o passe passa ao Nimbus; os casos de segurança de `DecodificadorDoPasseTest` ficam; os de
  formato do PyJWT saem. Depende da dúvida "as duas instalações que trocam passe estão no Java?"
  ([sessao, Dúvidas](../auditoria/sessao.md)).
