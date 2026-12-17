package br.com.confirmia.assistente.equipe.leads;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/**
 * Spec LD, LD2, D4 e P5, CALD.6: 5 por hora por IP, 3 por dia por número e 200 por dia no total. Acima disso, {@code 202} igual e nada gravado; o estouro do total manda um e-mail à equipe
 * no dia. IP e número só como HMAC em {@code equipe.tentativa}.
 */
class LeadsDoSiteLimitesTest extends BaseDosLeads {

	private MvcResultStatus enviar(String numero, String ip) {
		return new MvcResultStatus(status(postDeIp(ROTA, lead("whatsapp", numero), ip)));
	}

	private record MvcResultStatus(int valor) {
	}

	@Test
	void cald6_a_sexta_tentativa_do_mesmo_ip_na_hora_responde_202_e_nao_grava() {
		for (int i = 1; i <= 5; i++) {
			assertThat(enviar("42 99000-00" + (10 + i), "203.0.113.9").valor()).isEqualTo(202);
		}
		assertThat(totalDeLeads()).isEqualTo(5);
		assertThat(enviar("42 99000-0099", "203.0.113.9").valor()).as("a sexta responde igual").isEqualTo(202);
		assertThat(totalDeLeads()).as("e não grava").isEqualTo(5);
		// outro IP segue livre; uma hora depois o IP volta
		assertThat(enviar("42 99000-0098", "203.0.113.10").valor()).isEqualTo(202);
		assertThat(totalDeLeads()).isEqualTo(6);
		relogio.avancar(Duration.ofHours(1).plusMinutes(1));
		enviar("42 99000-0097", "203.0.113.9");
		assertThat(totalDeLeads()).isEqualTo(7);
	}

	@Test
	void cald6_a_quarta_tentativa_do_mesmo_numero_no_dia_responde_202_e_nao_grava() {
		for (int i = 0; i < 3; i++) {
			assertThat(enviar(NUMERO, "203.0.113." + (20 + i)).valor()).isEqualTo(202);
		}
		assertThat(leads().getFirst()).containsEntry("envios", 3);
		assertThat(enviar(NUMERO, "203.0.113.30").valor()).isEqualTo(202);
		assertThat(leads().getFirst()).as("a quarta não atualiza").containsEntry("envios", 3);
		assertThat(totalDeLeads()).isEqualTo(1);
		// outro número no mesmo IP segue livre
		assertThat(enviar("42 99000-0002", "203.0.113.31").valor()).isEqualTo(202);
		assertThat(totalDeLeads()).isEqualTo(2);
	}

	@Test
	void cald6_a_201a_do_dia_responde_202_nao_grava_e_manda_um_unico_email_no_dia() {
		// 199 tentativas já feitas hoje (sem passar por 199 pedidos): a 200ª ainda passa, a 201ª não
		semearComoDono("INSERT INTO equipe.tentativa (tipo, chave, criado_em) SELECT 'lead_dia', 'total', now() FROM generate_series(1, 199)");
		semearComoDono("UPDATE equipe.tentativa SET criado_em = '" + relogio.instant() + "' WHERE tipo = 'lead_dia'");
		assertThat(enviar("42 99000-0001", "203.0.113.40").valor()).isEqualTo(202);
		assertThat(totalDeLeads()).as("a 200ª grava").isEqualTo(1);
		carteiro.zerar();
		assertThat(enviar("42 99000-0002", "203.0.113.41").valor()).isEqualTo(202);
		assertThat(enviar("42 99000-0003", "203.0.113.42").valor()).isEqualTo(202);
		assertThat(totalDeLeads()).as("a 201ª e a 202ª não gravam").isEqualTo(1);
		assertThat(carteiro.enviados()).as("um e-mail só").hasSize(1);
		assertThat(carteiro.ultimo().assunto()).containsIgnoringCase("leads");
		// no dia seguinte volta, e o aviso do novo estouro é de novo um por dia
		relogio.avancar(Duration.ofDays(1));
		assertThat(enviar("42 99000-0004", "203.0.113.43").valor()).isEqualTo(202);
		assertThat(totalDeLeads()).isEqualTo(2);
	}

	@Test
	void cald6_so_os_20_primeiros_leads_novos_do_dia_mandam_email_e_o_21o_grava_sem_email() {
		for (int i = 1; i <= 25; i++) {
			assertThat(enviar("42 99100-" + String.format("%04d", i), "203.0.113." + (100 + i)).valor()).isEqualTo(202);
		}
		assertThat(totalDeLeads()).as("todos gravam").isEqualTo(25);
		assertThat(carteiro.enviados()).as("20 avisos, nenhum a mais").hasSize(20);
		// no dia seguinte a cota de avisos volta
		relogio.avancar(Duration.ofDays(1));
		carteiro.zerar();
		enviar("42 99100-0099", "203.0.113.200");
		assertThat(carteiro.enviados()).hasSize(1);
	}

	@Test
	void cald6_ip_e_numero_so_ficam_como_hmac_nas_tentativas() {
		enviar(NUMERO, "203.0.113.50");
		var chaves = linhasNaCamada("SELECT tipo, chave FROM equipe.tentativa WHERE tipo LIKE 'lead%' ORDER BY tipo");
		assertThat(chaves).extracting(l -> l.get("tipo")).containsExactly("lead_aviso", "lead_dia", "lead_ip", "lead_numero");
		for (var linha : chaves) {
			String chave = (String) linha.get("chave");
			assertThat(chave).doesNotContain("203.0.113.50").doesNotContain("900000");
		}
		assertThat(chaves.get(2).get("chave").toString()).hasSize(64);
		assertThat(chaves.get(3).get("chave").toString()).hasSize(64);
	}
}
