/**
 * O que cruza as camadas na conta de um cliente (spec C, D22): criar o cliente, o primeiro usuário dele e liberar o acesso. O SQL do schema {@code equipe} (a
 * {@code equipe.ativacao} e as funções {@code equipe.criar_cliente} e {@code equipe.mudar_situacao_do_cliente}) fica aqui e roda em
 * {@code ContextoDoCliente.naCamadaDaEquipe}; o que é do cliente roda em {@code entrarNoCliente}.
 */
@NullMarked
package br.com.confirmia.assistente.base.equipe.provisionamento;

import org.jspecify.annotations.NullMarked;
