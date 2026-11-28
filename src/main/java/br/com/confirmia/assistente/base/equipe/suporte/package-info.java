/**
 * O que a equipe guarda para atender os clientes (spec Suporte, S1 e S2): a fotografia de cada cliente ({@code equipe.resumo_do_cliente}) e o registro de atendimento do
 * suporte. Como todo SQL do schema {@code equipe}, mora aqui e roda em {@code ContextoDoCliente.naCamadaDaEquipe}; o módulo {@code suporte} só chama estas classes.
 * Só no perfil ATENDIMENTO e só com a chave {@code assistente.suporte.ativo} ligada.
 */
@NullMarked
package br.com.confirmia.assistente.base.equipe.suporte;

import org.jspecify.annotations.NullMarked;
