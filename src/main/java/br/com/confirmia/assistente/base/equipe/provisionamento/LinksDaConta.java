package br.com.confirmia.assistente.base.equipe.provisionamento;

import org.springframework.stereotype.Component;

/**
 * Os links dos e-mails (spec C, C2, D5, D6, D18): o token vai no fragmento ({@code #t=}), que não chega ao Caddy, ao log nem ao {@code Referer}; a tela o lê e o manda por
 * {@code POST}. O endereço é {@code assistente.conta.endereco-publico}.
 */
@Component
class LinksDaConta {

	private final PropriedadesDaConta propriedades;

	LinksDaConta(PropriedadesDaConta propriedades) {
		this.propriedades = propriedades;
	}

	String verificar(String token) {
		return propriedades.enderecoPublico() + "/admin/conta/verificar#t=" + token;
	}

	/** A tela que escolhe a senha nova, para a redefinição e para o convite. */
	String senha(String token) {
		return propriedades.enderecoPublico() + "/admin/conta/senha#t=" + token;
	}

	/** A tela em que a pessoa convidada para a equipe de uma clínica escolhe a senha e entra (spec E). */
	String convite(String token) {
		return propriedades.enderecoPublico() + "/admin/conta/convite#t=" + token;
	}

	/** A ficha do cadastro no painel da equipe (o aviso "cadastro enviado"): só o id do cliente, nenhum dado da pessoa. */
	String ficha(long clienteId) {
		return propriedades.enderecoPublico() + "/admin/equipe/cadastros/" + clienteId;
	}

	String entrar() {
		return propriedades.enderecoPublico() + "/admin/login";
	}

	/** Sem token: a tela de "esqueci a senha". */
	String esqueci() {
		return propriedades.enderecoPublico() + "/admin/conta/senha";
	}
}
