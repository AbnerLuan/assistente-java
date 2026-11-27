package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.teste.BaseDoCadastro;
import br.com.confirmia.assistente.logs.MascaraDoRegistro;
import br.com.confirmia.assistente.logs.TokenNoLog;

/**
 * Spec C, C2, D16, CAC.16: nem o token do link, nem a senha, nem o e-mail, nem a {@code EMAIL_API_KEY} aparecem em log, resposta, auditoria ou banco em claro; a máscara do log troca o
 * {@code #t=}, o {@code #c=} e os campos {@code token} e {@code codigo}; os nomes dos segredos novos estão na lista da máscara.
 */
@ExtendWith(OutputCaptureExtension.class)
class SegredosDoCadastroTest extends BaseDoCadastro {

	@Test
	void cac16_o_fluxo_inteiro_nao_deixa_token_senha_nem_email_em_log_resposta_auditoria_ou_banco(CapturedOutput saida) {
		var cadastro = cadastrar("sentinela.ana@clinica.com.br");
		assertThat(texto(cadastro)).doesNotContain("sentinela").doesNotContain(carteiro.tokenDoUltimo());
		String token = carteiro.tokenDoUltimo();
		String senha = "sentinela-senha-do-teste-1";
		var verificar = verificar(token, senha);
		assertThat(status(verificar)).isEqualTo(200);
		String sessao = corpo(verificar).get("token").asString();
		carteiro.zerar();
		enviar("POST", "/api/conta/senha/esqueci", null, json("email", "sentinela.ana@clinica.com.br"));
		String tokenDaSenha = carteiro.tokenDoUltimo();
		String novaSenha = "sentinela-senha-nova-2";
		enviar("POST", "/api/conta/senha/redefinir", null, json("token", tokenDaSenha, "senha", novaSenha));
		enviar("POST", "/api/auth/login", null, json("usuario", "sentinela.ana@clinica.com.br", "senha", novaSenha));

		for (String segredo : List.of(token, tokenDaSenha, senha, novaSenha, sessao)) {
			assertThat(saida.getAll()).as("log").doesNotContain(segredo);
			// só o hash do código vai ao banco; a senha só como scrypt
			assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE hash = ?", segredo)).isZero();
		}
		// o e-mail só aparece onde precisa: o pré-cadastro, a identidade e o login; nunca no log
		assertThat(saida.getAll()).doesNotContain("sentinela.ana@clinica.com.br");
		var senhas = linhasNoCliente(escalarNaCamada(Long.class, "SELECT cliente_id FROM equipe.ativacao"), "SELECT senha_hash FROM painel_usuario");
		assertThat((String) senhas.getFirst().get("senha_hash")).startsWith("scrypt$").doesNotContain(senha).doesNotContain(novaSenha);
		long clienteId = escalarNaCamada(Long.class, "SELECT cliente_id FROM equipe.ativacao");
		assertThat(escalarNoCliente(clienteId, Long.class, "SELECT count(*) FROM painel_auditoria WHERE alvo::text LIKE ? OR rota LIKE ? OR login LIKE ?",
				"%" + token + "%",
				"%" + token + "%", "%" + senha + "%")).isZero();
		assertThat(carteiro.enviados()).hasSize(1);
	}

	@Test
	void cac16_a_mascara_do_log_cobre_os_links_os_campos_e_os_segredos_novos() {
		assertThat(TokenNoLog.mascarar("GET https://app.deuretorno.com.br/admin/conta/verificar#t=" + "A".repeat(43) + " ok")).doesNotContain("A".repeat(43))
				.contains("#t=[token]");
		assertThat(TokenNoLog.mascarar("/admin/conta/google#c=abc123_-XYZ")).doesNotContain("abc123_-XYZ");
		assertThat(TokenNoLog.mascarar("{\"token\":\"segredo-do-token\",\"senha\":\"x\"}")).doesNotContain("segredo-do-token");
		assertThat(TokenNoLog.mascarar("{\"codigo\": \"codigo-secreto\"}")).doesNotContain("codigo-secreto");
		// idempotente
		String uma = TokenNoLog.mascarar("#t=" + "B".repeat(43));
		assertThat(TokenNoLog.mascarar(uma)).isEqualTo(uma);
		// os segredos novos entram na máscara pelos sufixos (_API_KEY, _SECRET): o valor do ambiente sai como ***
		var mascara = new MascaraDoRegistro(
				java.util.Map.of("EMAIL_API_KEY", "re_chave-sintetica-do-email-1", "GOOGLE_OAUTH_CLIENT_SECRET", "google-segredo-sintetico-1"), i -> "t",
				new br.com.confirmia.assistente.base.teste.MonotonicoDeTeste());
		assertThat(mascara.mascarar("a re_chave-sintetica-do-email-1 b google-segredo-sintetico-1")).isEqualTo("a *** b ***");
	}
}
