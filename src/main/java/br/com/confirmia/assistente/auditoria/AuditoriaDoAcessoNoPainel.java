package br.com.confirmia.assistente.auditoria;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.equipe.AuditoriaDoAcesso;
import br.com.confirmia.assistente.base.seguranca.Sessao;

/**
 * A abertura e o encerramento do acesso da equipe na {@code painel_auditoria} do cliente acessado (spec F4, D10): {@code usuario_id NULL} e {@code login
 * 'equipe:<login>'}, como toda escrita de um membro. Roda no contexto do cliente que o {@code AcessosDaEquipe} liga.
 */
@Component
class AuditoriaDoAcessoNoPainel implements AuditoriaDoAcesso {

	private final Auditoria auditoria;

	AuditoriaDoAcessoNoPainel(Auditoria auditoria) {
		this.auditoria = auditoria;
	}

	@Override
	public void registrar(String loginDoMembro, String metodo, String rota, String alvo, int status) {
		auditoria.registrar(new Sessao(null, Sessao.PREFIXO_DA_EQUIPE + loginDoMembro, false), metodo, rota, alvo, status);
	}
}
