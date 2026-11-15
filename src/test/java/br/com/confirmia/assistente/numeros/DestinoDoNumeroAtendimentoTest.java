package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** CA02.6 no ATENDIMENTO: o único tipo é MODULO, com os nomes de modulos.REGISTRADOS do perfil (só "atendimento"). */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class DestinoDoNumeroAtendimentoTest extends NumerosComEvolution {

	private MvcResultHolder cadastrarComDestino(String destinoJson) {
		var r = post("/api/numeros",
				"{\"instancia\":\"atend-b\",\"apelido\":\"B\",\"destino_padrao\":" + destinoJson + "}");
		return new MvcResultHolder(r);
	}

	private record MvcResultHolder(org.springframework.test.web.servlet.MvcResult r) {
	}

	@Test
	void ca02_6_modulo_atendimento_grava_tipo_modulo_sem_id() {
		var r = cadastrarComDestino("{\"tipo\":\"MODULO\",\"modulo\":\"atendimento\"}").r();
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var d = corpo(r).get("destino_padrao");
		assertThat(d.get("tipo").asString()).isEqualTo("MODULO");
		assertThat(d.get("id").isNull()).isTrue();
		assertThat(d.get("modulo").asString()).isEqualTo("atendimento");
		var linha = linha("atend-b");
		assertThat(linha).containsEntry("destino_padrao_tipo", "MODULO").containsEntry("destino_padrao_modulo",
				"atendimento");
		assertThat(linha.get("destino_padrao_id")).isNull();
	}

	@Test
	void ca02_6_tipos_do_pessoal_sao_desconhecidos_no_atendimento() {
		for (String tipo : new String[] { "AGENTE", "SERVICO", "modulo" }) {
			var r = cadastrarComDestino("{\"tipo\":\"" + tipo + "\",\"id\":1}").r();
			espera(r, 422, "Tipo de destino desconhecido: " + tipo + ". Existem: ['MODULO']");
		}
		assertThat(linha("atend-b")).isNull();
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_6_modulo_com_id_da_422_e_o_id_vem_antes_do_modulo() {
		espera(cadastrarComDestino("{\"tipo\":\"MODULO\",\"id\":1,\"modulo\":\"atendimento\"}").r(), 422,
				"O destino MODULO não leva id: informe só o módulo");
		espera(cadastrarComDestino("{\"tipo\":\"MODULO\",\"id\":1,\"modulo\":\"xpto\"}").r(), 422,
				"O destino MODULO não leva id: informe só o módulo");
	}

	@Test
	void ca02_6_modulo_desconhecido_ou_ausente_da_422_com_a_lista_do_perfil() {
		espera(cadastrarComDestino("{\"tipo\":\"MODULO\",\"modulo\":\"xpto\"}").r(), 422,
				"Módulo desconhecido: xpto. Existem: ['atendimento']");
		espera(cadastrarComDestino("{\"tipo\":\"MODULO\",\"modulo\":\"Atendimento\"}").r(), 422,
				"Módulo desconhecido: Atendimento. Existem: ['atendimento']");
		espera(cadastrarComDestino("{\"tipo\":\"MODULO\"}").r(), 422,
				"Módulo desconhecido: None. Existem: ['atendimento']");
		assertThat(linha("atend-b")).isNull();
	}

	@Test
	void ca02_6_patch_com_modulo_troca_e_null_limpa() {
		long id = semearNumero("atend-b");
		var r = patch(id, "{\"destino_padrao\":{\"tipo\":\"MODULO\",\"modulo\":\"atendimento\"}}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("destino_padrao").get("modulo").asString()).isEqualTo("atendimento");
		r = patch(id, "{\"destino_padrao\":null}");
		assertThat(corpo(r).get("destino_padrao").isNull()).isTrue();
		var linha = linha(id);
		assertThat(linha.get("destino_padrao_tipo")).isNull();
		assertThat(linha.get("destino_padrao_modulo")).isNull();
		r = patch(id, "{\"destino_padrao\":{\"tipo\":\"MODULO\",\"modulo\":\"xpto\"}}");
		espera(r, 422, "Módulo desconhecido: xpto. Existem: ['atendimento']");
	}
}
