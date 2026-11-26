package br.com.confirmia.assistente.base.cliente;

import org.jspecify.annotations.Nullable;

/**
 * Quem da equipe Deu Retorno está operando (spec F4, D3): o id do membro, o login (já normalizado), o papel, o acesso a um cliente (F4b; {@code null} na
 * instalação do próprio membro) e o modo. Vive dentro do {@link ContextoDoCliente}: a auditoria e as permissões sabem quem é sem parâmetro novo.
 */
public record SessaoDaEquipe(long membroId, String login, PapelDaEquipe papel, @Nullable Long acessoId, ModoDeAcesso modo) {

	/** A sessão de um membro na instalação dele (sem acesso a outro cliente). */
	public static SessaoDaEquipe propria(long membroId, String login, PapelDaEquipe papel) {
		return new SessaoDaEquipe(membroId, login, papel, null, ModoDeAcesso.PROPRIO);
	}

	public boolean comAcesso() {
		return acessoId != null;
	}
}
