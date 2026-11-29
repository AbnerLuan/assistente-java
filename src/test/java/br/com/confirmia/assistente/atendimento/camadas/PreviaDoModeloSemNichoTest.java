package br.com.confirmia.assistente.atendimento.camadas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/** Spec I2: com a chave do modelo de nicho desligada, a prévia do modelo não traz o bloco das regras do segmento, igual ao contexto real. */
@TestPropertySource(properties = "assistente.modelo-de-nicho.ativo=false")
class PreviaDoModeloSemNichoTest extends BaseDaConta {

	@Test
	void com_a_chave_desligada_a_previa_do_modelo_nao_tem_o_bloco_regras_do_nicho() {
		var corpo = json("nome", "Estética", "regras", "REGRA DO SEGMENTO", "instrucoes", "i", "mensagem_transferencia", "m");
		var r = enviar("POST", "/api/equipe/ia/segmentos/estetica/previa", tokenDaEquipe(), corpo);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var system = corpo(r).path("system");
		assertThat(system).hasSize(3);
		assertThat(system.toString()).doesNotContain("regras_do_nicho").doesNotContain("REGRA DO SEGMENTO");
	}
}
