/**
 * A cobrança do Deu Retorno (spec A, ADR-016): o estado da assinatura calculado dos fatos, o valor de cada vencimento, os preços versionados dos planos, as condições por cliente,
 * a régua de inadimplência e os avisos. Todo SQL do schema {@code equipe} mora aqui e roda em {@code ContextoDoCliente.naCamadaDaEquipe}; as rotas só chamam estas classes. Só no
 * perfil ATENDIMENTO. O Asaas fica em {@code asaas}.
 */
@NullMarked
package br.com.confirmia.assistente.base.equipe.cobranca;

import org.jspecify.annotations.NullMarked;
