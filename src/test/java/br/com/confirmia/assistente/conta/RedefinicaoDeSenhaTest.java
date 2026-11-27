package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.teste.BaseDoCadastro;

/**
 * Spec C, C2, D6, CAC.12: "esqueci a senha" manda um link de 1 hora para o e-mail verificado; redefinir troca o hash, derruba as sessões abertas, não abre sessão e o link não vale
 * de novo; e-mail que não existe recebe a mesma {@code 202} e nada sai.
 */
@ExtendWith(OutputCaptureExtension.class)
class RedefinicaoDeSenhaTest extends BaseDoCadastro {

	private static final String NOVA = "outra-senha-bem-forte-456";
	private String sessaoAntiga;

	@BeforeEach
	void umUsuarioComEmailVerificado() {
		cadastrar("ana@clinica.com.br");
		sessaoAntiga = corpo(verificar(carteiro.tokenDoUltimo())).get("token").asString();
		carteiro.zerar();
	}

	private MvcResultAlias esqueci(String email) {
		return new MvcResultAlias(enviar("POST", "/api/conta/senha/esqueci", null, json("email", email)));
	}

	@Test
	void cac12_o_link_chega_dura_uma_hora_troca_o_hash_derruba_as_sessoes_e_nao_vale_de_novo(CapturedOutput saida) {
		var pedido = esqueci("Ana@clinica.com.br");
		assertThat(status(pedido.r())).isEqualTo(202);
		assertThat(corpo(pedido.r()).toString()).isEqualTo("{\"ok\":true}");
		assertThat(carteiro.enviados()).hasSize(1);
		assertThat(carteiro.ultimo().html()).contains("/admin/conta/senha#t=");
		String token = carteiro.tokenDoUltimo();
		assertThat(saida.getAll()).doesNotContain(token);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE hash = ?", token)).isZero();

		var r = enviar("POST", "/api/conta/senha/redefinir", null, json("token", token, "senha", NOVA));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).propertyNames()).containsExactly("ok");
		// não abre sessão; a sessão antiga dá 401 e o link não vale de novo
		assertThat(status(obter("/api/eu", sessaoAntiga))).isEqualTo(401);
		var repetido = enviar("POST", "/api/conta/senha/redefinir", null, json("token", token, "senha", "mais-uma-senha-789"));
		assertThat(status(repetido)).isEqualTo(410);
		assertThat(detalhe(repetido)).isEqualTo("link_vencido");
		// entra pela tela de login com a senha nova, e a antiga não vale
		assertThat(status(enviar("POST", "/api/auth/login", null, json("usuario", "ana@clinica.com.br", "senha", SENHA)))).isEqualTo(401);
		assertThat(status(enviar("POST", "/api/auth/login", null, json("usuario", "ana@clinica.com.br", "senha", NOVA)))).isEqualTo(200);
		assertThat(saida.getAll()).doesNotContain(NOVA);
	}

	@Test
	void cac12_o_link_vence_em_uma_hora() {
		esqueci("ana@clinica.com.br");
		String token = carteiro.tokenDoUltimo();
		relogio.avancar(Duration.ofHours(1).plusMinutes(1));
		var r = enviar("POST", "/api/conta/senha/redefinir", null, json("token", token, "senha", NOVA));
		assertThat(status(r)).isEqualTo(410);
	}

	@Test
	void cac12_email_que_nao_existe_recebe_a_mesma_202_e_nada_sai() {
		var r = esqueci("ninguem@clinica.com.br");
		assertThat(status(r.r())).isEqualTo(202);
		assertThat(corpo(r.r()).toString()).isEqualTo("{\"ok\":true}");
		assertThat(carteiro.enviados()).isEmpty();
		// e-mail só de pré-cadastro (não verificado) também não recebe link de senha
		cadastrar("bia@clinica.com.br");
		carteiro.zerar();
		assertThat(status(esqueci("bia@clinica.com.br").r())).isEqualTo(202);
		assertThat(carteiro.enviados()).isEmpty();
	}

	@Test
	void cac12_um_link_novo_invalida_o_anterior() {
		esqueci("ana@clinica.com.br");
		String primeiro = carteiro.tokenDoUltimo();
		esqueci("ana@clinica.com.br");
		String segundo = carteiro.tokenDoUltimo();
		assertThat(status(enviar("POST", "/api/conta/senha/redefinir", null, json("token", primeiro, "senha", NOVA)))).isEqualTo(410);
		assertThat(status(enviar("POST", "/api/conta/senha/redefinir", null, json("token", segundo, "senha", NOVA)))).isEqualTo(200);
	}

	@Test
	void cac12_senha_fraca_ou_igual_ao_login_da_422_e_o_link_continua_valendo() {
		esqueci("ana@clinica.com.br");
		String token = carteiro.tokenDoUltimo();
		for (String ruim : List.of("curta-9", "x".repeat(129), "ana@clinica.com.br")) {
			assertThat(status(enviar("POST", "/api/conta/senha/redefinir", null, json("token", token, "senha", ruim)))).as(ruim).isEqualTo(422);
		}
		assertThat(status(enviar("POST", "/api/conta/senha/redefinir", null, json("token", token, "senha", NOVA)))).isEqualTo(200);
	}

	@Test
	void cac12_token_malformado_da_410_e_o_provedor_fora_da_202_igual() {
		assertThat(status(enviar("POST", "/api/conta/senha/redefinir", null, json("token", "abc", "senha", NOVA)))).isEqualTo(410);
		assertThat(status(enviar("POST", "/api/conta/senha/redefinir", null, json("token", "A".repeat(43), "senha", NOVA)))).isEqualTo(410);
		carteiro.falhar();
		// com o provedor fora a resposta é a mesma 202 (exista a conta ou não): a falha do envio não denuncia quem tem conta
		var existente = esqueci("ana@clinica.com.br");
		var inexistente = esqueci("ninguem@clinica.com.br");
		assertThat(status(existente.r())).isEqualTo(202);
		assertThat(texto(existente.r())).isEqualTo(texto(inexistente.r()));
		// o link do envio que falhou sai do banco; as contagens de taxa ficam
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE usado_em IS NULL")).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa WHERE tipo = 'email_endereco'")).isEqualTo(3L);
	}

	@Test
	void sem_carteiro_ou_cota_a_resposta_e_503_para_qualquer_e_mail() {
		long antes = escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa");
		carteiro.desligar();
		assertThat(status(esqueci("ana@clinica.com.br").r())).isEqualTo(503);
		assertThat(status(esqueci("ninguem@clinica.com.br").r())).isEqualTo(503);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa")).isEqualTo(antes);
	}

	private record MvcResultAlias(org.springframework.test.web.servlet.MvcResult r) {
	}
}
