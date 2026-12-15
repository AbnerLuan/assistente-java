package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.empresa.DadosDaEmpresa;
import br.com.confirmia.assistente.base.teste.BaseDoCadastro;

/** Spec U4, CAU4.3: número de suporte inválido (não só dígitos) vira {@code null}: a tela não mostra link quebrado. */
@TestPropertySource(properties = "assistente.painel-cliente.suporte-whatsapp=+55 (11) 9999")
class SuporteInvalidoNaSituacaoTest extends BaseDoCadastro {

	@Test
	void cau43_numero_invalido_vira_nulo() {
		cadastrar("ana@clinica.com.br");
		String sessao = corpo(verificar(carteiro.tokenDoUltimo())).get("token").asString();
		var situacao = corpo(obter("/api/conta/situacao", sessao));
		assertThat(situacao.get("suporte").get("whatsapp").isNull()).isTrue();
		assertThat(situacao.get("suporte").get("email").asString()).isEqualTo(DadosDaEmpresa.PADRAO.email());
	}
}
