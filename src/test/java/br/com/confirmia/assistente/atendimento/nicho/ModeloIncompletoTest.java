package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

/**
 * A recusa do modelo com marcador {@code [A ...]} (modelo_incompleto, nada gravado). O
 * modelo real, com os marcadores da Ju, vem do recurso de produção; os outros testes usam {@code nichos-completos}.
 */
@TestPropertySource(properties = {"assistente.modelo-de-nicho.ativo=true", "assistente.retomada.ativo=true",
		"assistente.modelo-de-nicho.local=classpath*:nichos"})
@Timeout(300)
class ModeloIncompletoTest extends BaseDoNicho {

	@BeforeEach
	void preparar() {
		numeroComoNovo(numA);
	}

	@Test
	void VE_anti_placeholder_o_modelo_real_com_marcador_e_422_modelo_incompleto_lista_os_campos_e_nao_grava_nada() {
		var r = aplicar(numA, "{\"nicho\":\"estetica\",\"sobrescrever\":true}");
		assertThat(status(r)).isEqualTo(422);
		// o formato de erro de sempre: só "detail", com os campos no texto
		assertThat(json(r).propertyNames()).containsExactly("detail");
		assertThat(json(r).path("detail").asString()).isEqualTo("modelo_incompleto: ia_instrucoes, ia_base, mensagem_transferencia, retomada");
		var linha = linhaDaConfig(numA);
		assertThat(linha.get("nicho")).isNull();
		assertThat(linha.get("ia_instrucoes")).isNull();
		assertThat(jdbc.sql("SELECT count(*) FROM retomada_config WHERE numero_id = ?").param(numA).query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria WHERE rota LIKE '%#antes'").query(Long.class).single()).isZero();
	}

	@Test
	void VE_anti_placeholder_so_conta_o_que_seria_copiado_sem_sobrescrever_o_campo_ja_preenchido_nao_e_checado() {
		config(numA, "ia_instrucoes", "Instruções da clínica.", "ia_base", "Base da clínica.", "mensagem_transferencia", "Já te respondo!");
		// a retomada (com marcador) seria copiada: o número sem tentativas ainda recebe, então a recusa lista só ela
		var r = aplicar(numA, "{\"nicho\":\"estetica\"}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(json(r).path("detail").asString()).isEqualTo("modelo_incompleto: retomada");
	}

	@Test
	void VE_anti_placeholder_todo_colchete_do_modelo_real_e_um_marcador_A_JU_ESCREVE() {
		// a trava recusa qualquer [...] (1 a 80 caracteres): o texto que sobra sem o prefixo "A JU ESCREVE" seria um placeholder solto
		var m = modelos.modelo("estetica").orElseThrow();
		var todos = new java.util.ArrayList<String>(java.util.List.of(m.instrucoes(), m.base(), m.mensagemTransferencia()));
		m.tentativas().forEach(t -> todos.add(t.texto()));
		var solto = java.util.regex.Pattern.compile("\\[(?!A JU ESCREVE)[^\\[\\]]{1,80}\\]");
		for (String texto : todos) {
			assertThat(solto.matcher(texto).find()).as(texto).isFalse();
		}
	}
}
