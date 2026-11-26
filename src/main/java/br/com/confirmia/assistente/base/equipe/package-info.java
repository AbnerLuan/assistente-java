/**
 * A camada da equipe Deu Retorno (spec F4, ADR-015): os membros, o dono semeado na subida e a linha de comando de recuperação. As tabelas moram no schema
 * {@code equipe}, fora do RLS do cliente; todo SQL que cita esse schema fica neste pacote e roda em {@code ContextoDoCliente.naCamadaDaEquipe}.
 */
@NullMarked
package br.com.confirmia.assistente.base.equipe;

import org.jspecify.annotations.NullMarked;
