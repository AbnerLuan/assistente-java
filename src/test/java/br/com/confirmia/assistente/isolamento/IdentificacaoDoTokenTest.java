package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.seguranca.ServicoDeToken;
import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * O que o filtro do cliente lê do token antes de haver cliente (spec F2, F2b, D10): só a assinatura e o tempo, nunca o banco. Dono, ou o id do
 * usuário; tudo o que o 401 de sempre recusaria dá vazio (e o 401 sai depois, do {@code SessaoInterceptor}).
 */
class IdentificacaoDoTokenTest extends TesteBase {

	@Autowired
	private ServicoDeToken servico;

	private String bearer(String token) {
		return "Bearer " + token;
	}

	@Test
	void o_dono_e_o_usuario_do_token_valido_sem_consultar_o_banco() {
		assertThat(servico.identificar(bearer(tokenDoDono()))).hasValueSatisfying(i -> assertThat(i.dono()).isTrue());
		// o usuário 987654 não existe em tabela nenhuma: a identificação é só do token
		assertThat(servico.identificar(bearer(tokenDoUsuario(987654)))).hasValueSatisfying(i -> {
			assertThat(i.dono()).isFalse();
			assertThat(i.usuarioId()).isEqualTo(987654L);
		});
		assertThat(servico.identificar("bearer " + tokenDoUsuario(5))).as("esquema em qualquer caixa").isPresent();
	}

	@Test
	void tudo_o_que_o_401_recusaria_nao_identifica_ninguem() {
		var vencido = assinar(CABECALHO, payload("\"u:5\"", "1", expiraEm(Duration.ofHours(-1))), SEGREDO);
		var deOutro = assinar(CABECALHO, payload("\"u:5\"", "1", expiraEm(Duration.ofHours(1))), "outro-segredo-sintetico-bem-diferente-e-longo");
		var semVersao = assinar(CABECALHO, payload("\"u:5\"", null, expiraEm(Duration.ofHours(1))), SEGREDO);
		var versaoTexto = assinar(CABECALHO, payload("\"u:5\"", "\"1\"", expiraEm(Duration.ofHours(1))), SEGREDO);
		var subZero = assinar(CABECALHO, payload("\"u:0\"", "1", expiraEm(Duration.ofHours(1))), SEGREDO);
		var subMalFeito = assinar(CABECALHO, payload("\"u:5x\"", "1", expiraEm(Duration.ofHours(1))), SEGREDO);
		var subNumero = assinar(CABECALHO, payload("5", "1", expiraEm(Duration.ofHours(1))), SEGREDO);
		var semExp = assinar(CABECALHO, payload("\"admin\"", null, null), SEGREDO);
		var algNenhum = assinar("{\"alg\":\"none\",\"typ\":\"JWT\"}", payload("\"admin\"", null, expiraEm(Duration.ofHours(1))), SEGREDO);
		for (String token : List.of(vencido, deOutro, semVersao, versaoTexto, subZero, subMalFeito, subNumero, semExp, algNenhum, "lixo", "a.b.c", "")) {
			assertThat(servico.identificar(bearer(token))).as(token).isEmpty();
		}
		assertThat(servico.identificar(null)).isEmpty();
		assertThat(servico.identificar("")).isEmpty();
		assertThat(servico.identificar("Bearer")).isEmpty();
		assertThat(servico.identificar("Basic " + tokenDoDono())).isEmpty();
		assertThat(servico.identificar(tokenDoDono())).as("sem o esquema").isEmpty();
	}
}
