package br.com.confirmia.assistente.atendimento.ensaio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Ensaio da primeira clinica, passo 4 (VE), o outro lado: com o modelo REAL da estetica (os marcadores {@code [A JU ESCREVE...]} ainda la), aplicar ao numero da clinica e
 * recusado com {@code 422 modelo_incompleto} e nada muda (nem a config, nem a retomada, nem a auditoria do "antes"). Sem {@code nichos-completos}: e o que esta na main hoje.
 */
@Timeout(300)
class EnsaioModeloComMarcadoresTest extends BaseDoEnsaio {

	@Test
	void passo4_com_os_marcadores_originais_aplicar_o_modelo_e_recusado_e_nada_muda() {
		var c = passo1();
		passo2(c);
		passo3(c);
		c.tokenDeAcesso = acessoDaEquipe(c, "editar");
		var antes = linhas(c.clienteId, "SELECT ia_instrucoes, ia_base, mensagem_transferencia, nicho, modo FROM atendimento_config WHERE numero_id = ?",
				c.numeroId).getFirst();
		var lista = httpGet("/api/atendimento/nichos", c.tokenDeAcesso);
		assertThat(status(lista)).isEqualTo(200);
		assertThat(texto(lista)).contains("estetica");
		// o numero ja nasceu com o modelo publicado (I3): sem sobrescrever nao ha o que preencher (200 sem mudar nada); sobrescrevendo, os marcadores sao recusados
		for (String corpo : new String[]{"{\"nicho\":\"estetica\",\"sobrescrever\":false}", "{\"nicho\":\"estetica\"}"}) {
			var r = http("POST", "/api/atendimento/numeros/" + c.numeroId + "/modelo", c.tokenDeAcesso, corpo);
			assertThat(status(r)).as(corpo + " " + texto(r)).isEqualTo(200);
			assertThat(corpo(r).get("preenchidos")).isEmpty();
		}
		var r = http("POST", "/api/atendimento/numeros/" + c.numeroId + "/modelo", c.tokenDeAcesso, "{\"nicho\":\"estetica\",\"sobrescrever\":true}");
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").asString()).startsWith("modelo_incompleto");
		var depois = linhas(c.clienteId, "SELECT ia_instrucoes, ia_base, mensagem_transferencia, nicho, modo FROM atendimento_config WHERE numero_id = ?",
				c.numeroId).getFirst();
		assertThat(depois).isEqualTo(antes);
		assertThat(depois.get("nicho")).isEqualTo("estetica");
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM retomada_config WHERE ligada")).isZero();
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM painel_auditoria WHERE rota LIKE '%modelo#antes'")).isZero();
		// a clinica tambem nao consegue aplicar (e da equipe) e o nicho inexistente e 404
		assertThat(status(http("POST", "/api/atendimento/numeros/" + c.numeroId + "/modelo", c.token, "{\"nicho\":\"estetica\"}"))).isEqualTo(403);
		assertThat(status(http("POST", "/api/atendimento/numeros/" + c.numeroId + "/modelo", c.tokenDeAcesso, "{\"nicho\":\"nao-existe\"}"))).isEqualTo(404);
	}
}
