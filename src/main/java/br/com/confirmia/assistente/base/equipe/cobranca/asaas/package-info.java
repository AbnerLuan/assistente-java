/**
 * O Asaas (spec A, A2 e A3): o cliente HTTP (ADR-008), o mapa de status e valores, a ligação da assinatura, a sincronização, a caixa de entrada do webhook, o tratamento dos eventos, o
 * reprocesso e a conciliação diária. O Asaas é a fonte da verdade: o webhook é só o aviso, e nada do corpo dele é aplicado sem a leitura da cobrança pela API (D10). Nenhuma chave, token ou
 * corpo vai a log, resposta ou banco.
 */
@NullMarked
package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import org.jspecify.annotations.NullMarked;
