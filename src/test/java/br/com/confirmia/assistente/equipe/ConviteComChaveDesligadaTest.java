package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDoCadastro;

/**
 * Spec C, C2, D12 e D16: com a chave {@code cadastro-aberto} desligada (a produção tem a {@code EMAIL_API_KEY} e a chave fechada) o convite não sai: o link dele passaria pela rota pública
 * de redefinição, que responde 404 com a chave fechada. A equipe recebe a senha temporária, como na C1, e nenhum e-mail sai.
 */
@TestPropertySource(properties = "assistente.conta.cadastro-aberto=false")
class ConviteComChaveDesligadaTest extends BaseDoCadastro {

	@Test
	void com_o_carteiro_ligado_e_a_chave_desligada_a_equipe_recebe_a_senha_temporaria_e_nenhum_email_sai() {
		var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Clínica Chave Fechada", "estetica", "Dra. E", "e@clinica.com.br"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("senha_temporaria").asString()).hasSize(16);
		assertThat(carteiro.enviados()).isEmpty();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE tipo = 'convite'")).isZero();
		// e a senha temporária entra, como sempre
		var login = enviar("POST", "/api/auth/login", null, json("usuario", "e@clinica.com.br", "senha", corpo(r).get("senha_temporaria").asString()));
		assertThat(status(login)).isEqualTo(200);
	}
}
