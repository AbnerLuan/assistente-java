/**
 * Entrar com Google pelo OpenID Connect (spec C, C4, D7): a configuração, o cookie assinado que prende {@code state}, {@code nonce} e PKCE ao navegador, a troca do {@code code} no
 * endpoint de token, a JWKS do Google (com cache e rotação) e a conferência do {@code id_token}. Nada aqui sabe de cliente, de banco nem da camada da equipe: o que vira conta mora em
 * {@code base.equipe.provisionamento}.
 */
@NullMarked
package br.com.confirmia.assistente.base.google;

import org.jspecify.annotations.NullMarked;
