package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** CA07.15: pareamento duplicado (CA35.7): o mesmo ownerJid em duas instancias conectadas vira aviso em /api/numeros. */
@ExtendWith(OutputCaptureExtension.class)
class PareamentoDuplicadoTest extends BaseDeConexao {

	private static final String DONO = "5500000000011@s.whatsapp.net";

	private long aberto(String instancia, Object dono) {
		long id = numero(instancia, "open", "conectado", "2026-10-12T10:00:00");
		evo.instancias().get(instancia).ownerJid = dono;
		return id;
	}

	// port: test_ca35_7_mesmo_celular_em_duas_instancias_avisa_nas_duas
	@Test
	void ca07_15_mesmo_celular_em_duas_instancias_avisa_nas_duas() {
		long b = aberto("b", DONO);
		long c = aberto("c", DONO);
		verificacao.verificarNumeros();
		assertThat(avisoDe(b)).isEqualTo("Este celular também está conectado na instância c");
		assertThat(avisoDe(c)).isEqualTo("Este celular também está conectado na instância b");
	}

	// port: test_ca35_7_sem_duplicidade_sem_aviso
	@Test
	void ca07_15_sem_duplicidade_o_aviso_e_nulo() {
		long b = aberto("b", DONO);
		long c = aberto("c", "5500000000012@s.whatsapp.net");
		verificacao.verificarNumeros();
		assertThat(avisoDe(b)).isNull();
		assertThat(avisoDe(c)).isNull();
		assertThat(avisoDe(idDoPrincipal)).isNull();
	}

	// port: test_ca35_7_tres_instancias_citam_as_duas_outras
	@Test
	void ca07_15_tres_instancias_citam_as_duas_outras_por_nome_em_ordem_separadas_por_virgula() {
		long b = aberto("b", DONO);
		long c = aberto("c", DONO);
		long n = aberto("nova-1", DONO);
		verificacao.verificarNumeros();
		assertThat(avisoDe(b)).isEqualTo("Este celular também está conectado na instância c, nova-1");
		assertThat(avisoDe(c)).isEqualTo("Este celular também está conectado na instância b, nova-1");
		assertThat(avisoDe(n)).isEqualTo("Este celular também está conectado na instância b, c");
	}

	// port: test_ca35_7_outra_instancia_de_fora_do_banco_tambem_conta_e_so_o_nome
	@Test
	void ca07_15_a_outra_instancia_de_fora_do_banco_tambem_conta_e_so_o_nome_aparece() {
		long b = aberto("b", DONO);
		evo.instancia("de-fora", "open", DONO);
		verificacao.verificarNumeros();
		assertThat(avisoDe(b)).isEqualTo("Este celular também está conectado na instância de-fora");
		assertThat(jdbc.sql("SELECT count(*) FROM numero WHERE instancia = 'de-fora'").query(Integer.class).single()).isZero();
	}

	// port: test_ca35_7_aviso_nunca_vaza_telefone_nem_dados_da_outra_instancia
	@Test
	void ca07_15_o_aviso_nunca_traz_telefone_nem_token() {
		long b = aberto("b", DONO);
		aberto("c", DONO);
		evo.instancias().get("c").token = "TOKENSEGREDOdoC";
		verificacao.verificarNumeros();
		assertThat(avisoDe(b)).doesNotContain("5500000000011").doesNotContain("@s.whatsapp.net").doesNotContain("TOKENSEGREDO");
		assertThat(texto(get("/api/numeros"))).doesNotContain("TOKENSEGREDO");
	}

	// port: test_ca35_7_aviso_some_quando_a_duplicidade_acaba
	@Test
	void ca07_15_o_aviso_some_quando_a_duplicidade_acaba() {
		long b = aberto("b", DONO);
		aberto("c", DONO);
		verificacao.verificarNumeros();
		assertThat(avisoDe(b)).isNotNull();
		evo.instancias().get("c").ownerJid = "5500000000012@s.whatsapp.net";
		verificacao.verificarNumeros();
		assertThat(avisoDe(b)).isNull();
	}

	@Test
	void ca07_15_o_aviso_aparece_em_qualquer_status_inclusive_conectado() {
		long b = aberto("b", DONO);
		aberto("c", DONO);
		verificacao.verificarNumeros();
		assertThat(numeroDaLista(b).get("status").asString()).isEqualTo("conectado");
		assertThat(avisoDe(b)).isNotNull();
	}

	// port: test_ca35_7_aviso_vai_para_o_log_so_quando_muda
	@Test
	void ca07_15_o_warning_sai_so_quando_o_aviso_muda(CapturedOutput saida) {
		aberto("b", DONO);
		aberto("c", DONO);
		verificacao.verificarNumeros();
		verificacao.verificarNumeros();
		String esperado = "Instância b: Este celular também está conectado na instância c";
		assertThat(saida.getAll().split(java.util.regex.Pattern.quote(esperado), -1)).hasSize(2);
		aberto("nova-1", DONO);
		verificacao.verificarNumeros();
		assertThat(saida.getAll()).contains("Instância b: Este celular também está conectado na instância c, nova-1");
	}

	// port: test_ca35_7_fetch_instances_fora_do_ar_mantem_avisos_e_nao_quebra
	@Test
	void ca07_15_fetch_instances_fora_do_ar_mantem_os_avisos_e_nao_quebra(CapturedOutput saida) {
		long b = aberto("b", DONO);
		aberto("c", DONO);
		verificacao.verificarNumeros();
		evo.falhar("fetch", "500");
		verificacao.verificarNumeros();
		assertThat(avisoDe(b)).isEqualTo("Este celular também está conectado na instância c");
		assertThat(saida.getAll()).contains("Verificação: fetchInstances indisponível (ErroEvolution): avisos de pareamento duplicado mantidos");
	}

	// port: test_ca35_7_ninguem_conectado_nao_consulta_fetch_instances
	@Test
	void ca07_15_sem_numero_conectado_nenhum_fetch_instances() {
		semPrincipal();
		long b = numero("b", "connecting", "conectando", "2026-10-12T10:00:00");
		verificacao.verificarNumeros();
		assertThat(evo.chamadas("fetch")).isEmpty();
		assertThat(avisoDe(b)).isNull();
	}

	@Test
	void ca07_15_sem_ninguem_conectado_os_avisos_antigos_somem() {
		long b = aberto("b", DONO);
		aberto("c", DONO);
		verificacao.verificarNumeros();
		assertThat(avisoDe(b)).isNotNull();
		evo.instancias().get("b").estado = "connecting";
		evo.instancias().get("c").estado = "connecting";
		evo.instancias().get(principal()).estado = "connecting";
		verificacao.verificarNumeros();
		assertThat(avisoDe(b)).isNull();
	}

	// port: test_ca35_7_owner_jid_ausente_ou_estranho_nao_avisa
	@Test
	void ca07_15_owner_jid_ausente_ou_estranho_nao_avisa() {
		for (Object estranho : new Object[] { null, "", 123, List.of("x"), false }) {
			evo.zerar();
			evo.instancia(principal(), "open", JID_PRINCIPAL);
			long b = aberto("b", estranho);
			long c = aberto("c", estranho);
			estado.reiniciar();
			verificacao.verificarNumeros();
			assertThat(avisoDe(b)).as(String.valueOf(estranho)).isNull();
			assertThat(avisoDe(c)).isNull();
			jdbc.sql("DELETE FROM numero WHERE instancia IN ('b','c')").update();
		}
	}

	// port: test_borda2_mesmo_celular_derruba_a_instancia_antiga
	@Test
	void ca07_15_mesmo_celular_derruba_a_instancia_antiga_e_o_alerta_vem_do_status_em() {
		long antiga = numero("antiga", "close", "desconectado", "2026-10-12T08:00:00");
		long nova = numero("nova-1", "open", "conectado", "2026-10-12T09:00:00");
		evo.instancias().get("nova-1").ownerJid = DONO;
		var problemas = verificacao.verificarNumeros();
		assertThat(problemas).hasSize(1);
		assertThat(problemas.getFirst()).contains("ANTIGA");
		assertThat(hc.pings()).hasSize(1);
		assertThat(hc.pings().getFirst().metodo()).isEqualTo("POST");
		assertThat(hc.pings().getFirst().corpo()).contains("ANTIGA").doesNotContain("NOVA-1");
		assertThat(antiga).isPositive();
		assertThat(nova).isPositive();
	}
}
