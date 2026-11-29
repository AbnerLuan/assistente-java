/**
 * As camadas da IA com versão (spec I1): regras fixas e modelos de segmento ({@code equipe.ia_*}). Como todo SQL do schema {@code equipe}, mora aqui; a leitura do que vale
 * hoje é por função do resolvedor (de qualquer sessão) e a publicação roda em {@code ContextoDoCliente.naCamadaDaEquipe}. Só no perfil ATENDIMENTO.
 */
@NullMarked
package br.com.confirmia.assistente.base.equipe.ia;

import org.jspecify.annotations.NullMarked;
