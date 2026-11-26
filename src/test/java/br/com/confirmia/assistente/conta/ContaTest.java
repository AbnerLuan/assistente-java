package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/**
 * Spec C, C1, D14: {@code GET /api/conta} devolve o prefixo da conexão do cliente logado ({@code atend-c<id>-}), para o painel montar o identificador sem ler
 * a mensagem do 422; o cliente da instalação não tem prefixo.
 */
class ContaTest extends BaseDaConta {

	@Test
	void o_cliente_criado_pela_equipe_recebe_o_prefixo_dele_e_cada_um_o_seu() {
		var a = criarCliente("Clínica A", "a@exemplo.com.br");
		var b = criarCliente("Clínica B", "b@exemplo.com.br");
		liberarDaTrocaDeSenha(a);
		liberarDaTrocaDeSenha(b);
		var ra = obter("/api/conta", tokenDoUsuarioNoCliente(a.usuarioId()));
		assertThat(status(ra)).isEqualTo(200);
		assertThat(corpo(ra).propertyNames()).containsExactly("prefixo_conexao");
		assertThat(corpo(ra).get("prefixo_conexao").asString()).isEqualTo("atend-c" + a.clienteId() + "-");
		assertThat(corpo(obter("/api/conta", tokenDoUsuarioNoCliente(b.usuarioId()))).get("prefixo_conexao").asString())
				.isEqualTo("atend-c" + b.clienteId() + "-");
	}

	@Test
	void sem_sessao_da_401() {
		assertThat(status(obter("/api/conta", null))).isEqualTo(401);
	}
}
