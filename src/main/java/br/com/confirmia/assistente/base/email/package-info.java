/**
 * O envio de e-mail do Deu Retorno (spec C, C2, D17): a interface do carteiro, o adaptador HTTP do provedor (Resend), o carteiro desligado, a cota do plano e os
 * modelos das mensagens. Nada aqui sabe de cliente nem da camada da equipe: a contagem dos envios mora no banco, atrás de {@link br.com.confirmia.assistente.base.email.ContadorDeEnvios}.
 */
@NullMarked
package br.com.confirmia.assistente.base.email;

import org.jspecify.annotations.NullMarked;
