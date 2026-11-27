package br.com.confirmia.assistente.atendimento.ensaio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

/** Só a chave de proximo-passo desligada: o campo `proximos_passos` do Início vem null e o outro continua (spec V, D8/D13). */
@TestPropertySource(properties = {"assistente.proximo-passo.ativo=false", "assistente.modelo-de-nicho.local=classpath*:nichos-completos"})
@Timeout(600)
class EnsaioInicioSemProximoPassoTest extends BaseDoEnsaio {

	@Test
	void so_o_campo_da_chave_desligada_vem_null() {
		var a = ate4();
		var r = httpGet("/api/cliente/inicio?dias=7", a.token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var inicio = corpo(r);
		assertThat(inicio.get("proximos_passos").isNull()).isTrue();
		assertThat(inicio.get("retomadas").isNull()).isFalse();
	}
}
