package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA08.9: idsDoBot (canal.py:294-322, 355-376). O cache é a própria coluna: com o telefone gravado a Evolution não é
 * consultada; sem ele, fetchInstances?instanceName= uma vez e o ownerJid vira numero.telefone (ou bot_lid, se for LID).
 * Fonte: test_v2_owner_jid_* e test_v2_bot_lid_* de test_spec02_canal.py.
 */
@Timeout(60)
class IdsDoBotTest extends BaseComEvolution {

	private static final String DONO = "5500000000050";

	private Map<String, Object> numero() {
		return jdbc.sql("SELECT telefone, bot_lid FROM numero WHERE id = ?").param(idPrincipal).query().listOfRows().getFirst();
	}

	private void semTelefone() {
		jdbc.sql("UPDATE numero SET telefone = NULL WHERE id = ?").param(idPrincipal).update();
	}

	private void botLid(String lid) {
		jdbc.sql("UPDATE numero SET bot_lid = ? WHERE id = ?").params(lid, idPrincipal).update();
	}

	private void donoNaEvolution(Object ownerJid) {
		evo.instancia(principal(), "open", ownerJid);
	}

	@Test
	void ca08_9_com_telefone_gravado_nao_consulta_a_evolution() {
		assertThat(canal(idPrincipal).idsDoBot()).containsExactly(JID1);
		assertThat(evo.chamadas("fetch")).isEmpty();
	}

	@Test
	void ca08_9_telefone_e_lid_gravados_devolvem_os_dois_sem_consultar() {
		botLid(LID1);
		assertThat(canal(idPrincipal).idsDoBot()).containsExactlyInAnyOrder(JID1, LID1);
		assertThat(evo.chamadas("fetch")).isEmpty();
	}

	@Test
	void ca08_9_bot_lid_gravado_sem_o_sufixo_e_normalizado() {
		botLid("100000000000001");
		assertThat(canal(idPrincipal).idsDoBot()).containsExactlyInAnyOrder(JID1, LID1);
	}

	@Test
	void ca08_9_bot_lid_em_branco_nao_entra() {
		botLid("   ");
		assertThat(canal(idPrincipal).idsDoBot()).containsExactly(JID1);
	}

	@Test
	void ca08_9_sem_telefone_consulta_o_fetch_instances_uma_vez_e_grava_o_telefone_do_owner_jid() {
		semTelefone();
		botLid(LID1);
		donoNaEvolution(DONO + "@s.whatsapp.net");
		var ids = canal(idPrincipal).idsDoBot();

		assertThat(ids).containsExactlyInAnyOrder(DONO + "@s.whatsapp.net", LID1);
		assertThat(evo.chamadas("fetch")).hasSize(1);
		var p = evo.chamadas("fetch").getFirst();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.consulta()).isEqualTo("instanceName=" + principal());
		assertThat(p.header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
		assertThat(numero().get("telefone")).isEqualTo(DONO);
		// com o telefone gravado, o canal seguinte não consulta de novo
		assertThat(canal(idPrincipal).idsDoBot()).containsExactlyInAnyOrder(DONO + "@s.whatsapp.net", LID1);
		assertThat(evo.chamadas("fetch")).hasSize(1);
	}

	@Test
	void ca08_9_owner_jid_com_sufixo_de_aparelho_grava_so_os_digitos() {
		semTelefone();
		donoNaEvolution(DONO + ":12@s.whatsapp.net");
		assertThat(canal(idPrincipal).idsDoBot()).containsExactly(DONO + "@s.whatsapp.net");
		assertThat(numero().get("telefone")).isEqualTo(DONO);
	}

	// port: test_v2_owner_jid_lid_grava_bot_lid_e_nao_telefone
	@Test
	void ca08_9_owner_jid_lid_grava_bot_lid_e_nao_telefone() {
		semTelefone();
		donoNaEvolution("100000000000050@lid");
		var ids = canal(idPrincipal).idsDoBot();
		assertThat(numero().get("telefone")).isNull();
		assertThat(numero().get("bot_lid")).isEqualTo("100000000000050@lid");
		assertThat(ids).containsExactly("100000000000050@lid");
		assertThat(log.tem("WARNING", "A Evolution não informou o telefone no ownerJid da instância " + principal())).isTrue();
	}

	@Test
	void ca08_9_owner_jid_lid_diferente_do_gravado_vira_o_bot_lid() {
		semTelefone();
		botLid(LID1);
		donoNaEvolution(LID2);
		var ids = canal(idPrincipal).idsDoBot();
		assertThat(numero().get("bot_lid")).isEqualTo(LID2);
		assertThat(ids).contains(LID2);
	}

	// port: test_v2_owner_jid_lid_nao_mexe_no_telefone_ja_gravado_e_nao_consulta
	@Test
	void ca08_9_telefone_gravado_com_owner_jid_lid_na_evolution_nao_consulta_nem_muda_nada() {
		donoNaEvolution(LID2);
		assertThat(canal(idPrincipal).idsDoBot()).containsExactly(JID1);
		assertThat(evo.chamadas("fetch")).isEmpty();
		assertThat(numero().get("telefone")).isEqualTo(TEL1);
		assertThat(numero().get("bot_lid")).isNull();
	}

	@Test
	void ca08_9_lid_igual_ao_gravado_nao_regrava() {
		semTelefone();
		botLid(LID2);
		donoNaEvolution(LID2);
		// qualquer UPDATE de bot_lid vira erro: o canal não pode nem tentar
		jdbc.sql("CREATE TRIGGER sem_regravar_lid BEFORE UPDATE OF bot_lid ON numero BEGIN SELECT RAISE(ABORT, 'regravou'); END")
			.update();
		var ids = canal(idPrincipal).idsDoBot();
		assertThat(ids).containsExactly(LID2);
		assertThat(log.tem("ERROR", "Falha ao gravar o LID")).as(log.tudo()).isFalse();
		assertThat(numero().get("bot_lid")).isEqualTo(LID2);
	}

	// port: test_v2_owner_jid_estranho_nao_quebra_nem_grava
	@Test
	void ca08_9_owner_jid_estranho_nao_quebra_nem_grava() {
		List<Object> estranhos = List.of("lixo", "5500000000050@c.us", "5500000000050", "123", 123, List.of("x"),
				Map.of("a", 1), "5500000000050@S.WHATSAPP.NET", " 5500000000050@s.whatsapp.net", "1234567@s.whatsapp.net",
				"120363000000000001@g.us");
		for (Object dono : estranhos) {
			semTelefone();
			donoNaEvolution(dono);
			var ref = new java.util.Set[1];
			assertThatCode(() -> ref[0] = canal(idPrincipal).idsDoBot()).as(String.valueOf(dono)).doesNotThrowAnyException();
			assertThat(ref[0]).as(String.valueOf(dono)).isEmpty();
			assertThat(numero().get("telefone")).as(String.valueOf(dono)).isNull();
			assertThat(numero().get("bot_lid")).as(String.valueOf(dono)).isNull();
		}
		assertThat(evo.chamadas("fetch")).as("consultou a Evolution uma vez por caso").hasSize(estranhos.size());
	}

	@Test
	void ca08_9_owner_jid_ausente_ou_instancia_desconhecida_na_evolution_nao_quebra() {
		semTelefone();
		botLid(LID1);
		// a instância nem existe na Evolution: o fetch devolve lista vazia
		evo.instancias().remove(principal());
		assertThat(canal(idPrincipal).idsDoBot()).containsExactly(LID1);
		assertThat(numero().get("telefone")).isNull();
	}

	@Test
	void ca08_9_evolution_fora_nao_quebra_e_devolve_o_que_tiver() {
		semTelefone();
		botLid(LID1);
		evo.falhar("fetch", "500");
		var ids = canal(idPrincipal).idsDoBot();
		assertThat(ids).containsExactly(LID1);
		assertThat(numero().get("telefone")).isNull();
		assertThat(log.tem("ERROR", "Falha ao descobrir o número do bot na Evolution (instância " + principal() + ")")).isTrue();
		// sem telefone, tenta de novo na próxima mensagem
		evo.curar("fetch");
		donoNaEvolution(DONO + "@s.whatsapp.net");
		assertThat(canal(idPrincipal).idsDoBot()).containsExactlyInAnyOrder(LID1, DONO + "@s.whatsapp.net");
	}

	@Test
	void ca08_9_falha_ao_gravar_o_telefone_so_gera_log_e_o_id_continua_valendo() {
		semTelefone();
		donoNaEvolution(DONO + "@s.whatsapp.net");
		jdbc.sql("CREATE TRIGGER sem_telefone BEFORE UPDATE OF telefone ON numero BEGIN SELECT RAISE(ABORT, 'falha'); END").update();
		var ids = canal(idPrincipal).idsDoBot();
		assertThat(ids).containsExactly(DONO + "@s.whatsapp.net");
		assertThat(log.tem("ERROR", "Falha ao gravar o telefone do número " + principal())).isTrue();
	}

	@Test
	void ca08_9_o_ids_do_bot_de_um_numero_nunca_traz_o_telefone_de_outro() {
		numeroBeta();
		assertThat(canal(idPrincipal).idsDoBot()).doesNotContain(JID2).containsExactly(JID1);
	}
}
