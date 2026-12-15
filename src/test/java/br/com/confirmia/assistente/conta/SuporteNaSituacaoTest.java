package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.empresa.DadosDaEmpresa;
import br.com.confirmia.assistente.base.teste.BaseDoCadastro;

/** Spec U4, CAU4.3: com o WhatsApp de suporte configurado, {@code GET /api/conta/situacao} traz o número (só dígitos); o e-mail vem sempre. */
@TestPropertySource(properties = "assistente.painel-cliente.suporte-whatsapp=5511999990000")
class SuporteNaSituacaoTest extends BaseDoCadastro {

	@Test
	void cau43_com_o_whatsapp_configurado_a_situacao_traz_o_numero() {
		cadastrar("ana@clinica.com.br");
		String sessao = corpo(verificar(carteiro.tokenDoUltimo())).get("token").asString();
		var situacao = corpo(obter("/api/conta/situacao", sessao));
		assertThat(situacao.get("suporte").get("whatsapp").asString()).isEqualTo("5511999990000");
		assertThat(situacao.get("suporte").get("email").asString()).isEqualTo(DadosDaEmpresa.PADRAO.email());
	}
}
