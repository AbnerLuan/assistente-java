package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec Z, N1 (CAZ.17) na sessão de "ver como": a equipe com acesso ao cliente que aceitou a v1 não lê a v1 por esse caminho (404, como quem não aceitou); a vigente segue
 * pública e o próprio usuário do cliente lê o que aceitou.
 */
class TermoAnteriorNoVerComoTest extends BaseDoSuporte {

	private static final String V1 = "/api/conta/termos/termos-de-uso/1";

	@Test
	void sessao_de_acesso_ao_cliente_que_aceitou_a_v1_recebe_404_e_o_proprio_usuario_le() {
		PostgresDeTeste.compartilhado().semearComoDono(A,
				"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termos-de-uso', '1', 'x', now(), 'painel')");
		assertThat(status(obterFora(V1, tokenDoUsuarioDeA()))).as("o cliente que aceitou").isEqualTo(200);
		for (String modo : new String[]{"ver", "editar"}) {
			String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), A, modo, "editar".equals(modo) ? "suporte da clinica" : null));
			assertThat(status(obterFora(V1, acesso))).as("ver como (" + modo + ")").isEqualTo(404);
			assertThat(status(obterFora("/api/conta/termos/termos-de-uso/2", acesso))).as("a vigente").isEqualTo(200);
		}
	}
}
