package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * QA da AG6 (DG6.4): a Evolution fora do ar, recusando (4xx), com resposta incerta (500, conexão derrubada, sem id) no envio da oferta. Recusado: a oferta é desfeita (o horário não fica preso a
 * uma mensagem que ninguém recebeu) e a vaga vai à próxima. Incerto: a oferta fica e a mensagem nunca é reenviada (garantia 6). Tudo na Evolution falsa do loopback; nenhum WhatsApp real.
 */
class QaEsperaEnvioForaDoArTest extends BaseDaEspera {

	private long enviosPara(String jid) {
		return enviadasAo(jid).size();
	}

	@Test
	void cag6_4_evolution_recusa_400_a_oferta_e_desfeita_o_horario_nao_fica_preso_e_vai_a_proxima() {
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		var a = entrar(ana, dias(), periodos());
		var b = entrar(bia, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		evo.roteiroDoSendText("400");

		lacoDaEspera.voltarEmCadaCliente();

		assertThat(ofertasEmAberto()).as("sem mensagem não há oferta").isZero();
		assertThat(contarDaAgenda("agenda_ocupacao")).as("o horário voltou a ficar livre").isZero();
		assertThat(situacaoDaEntrada(a.id())).as("a que não recebeu volta à fila").isEqualTo("ativa");
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_compromisso WHERE wa_msg_id LIKE 'espera:%' AND situacao = 'cancelado'").query(Long.class).single())
				.isEqualTo(1);

		// a próxima volta (passado o espaçamento) leva a vaga à Bia, que não ficou travada atrás da falha da Ana
		voltaDaEspera(400);
		voltaDaEspera(400);
		assertThat(ofertasRecebidas(CLI2)).as("a vaga reaparece e vai à próxima").hasSize(1);
		assertThat(situacaoDaEntrada(b.id())).isEqualTo("ofertada");
		assertThat(ofertasEmAberto()).isEqualTo(1);
		assertThat(contarDaAgenda("agenda_ocupacao")).isEqualTo(1);
	}

	@Test
	void cag6_4_evolution_recusa_a_unica_entrada_nao_deixa_pendente_e_nao_gasta_o_teto_em_loop() {
		long ana = conversaDe(CLI, "Ana");
		entrar(ana, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		evo.roteiroDoSendText("400", "400", "400", "400", "400", "400");

		for (int i = 0; i < 6; i++) {
			voltaDaEspera(400);
		}

		assertThat(ofertasEmAberto()).isZero();
		assertThat(contarDaAgenda("agenda_ocupacao")).isZero();
		assertThat(enviosPara(CLI)).as("a mesma oferta (mesmo início) não é martelada na Evolution a cada volta").isLessThanOrEqualTo(2);
	}

	@ParameterizedTest
	@ValueSource(strings = {"500", "recusada"})
	void cag6_4_resposta_incerta_mantem_a_oferta_e_nunca_reenvia(String modo) {
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		var a = entrar(ana, dias(), periodos());
		var b = entrar(bia, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		evo.roteiroDoSendText(modo);

		lacoDaEspera.voltarEmCadaCliente();
		assertThat(enviosPara(CLI)).isEqualTo(1);
		assertThat(jdbc.sql("SELECT estado FROM agenda_envio WHERE tipo = 'oferta_da_espera'").query(String.class).single()).as("a reserva fica incerta")
				.isEqualTo("incerta");
		assertThat(situacaoDaEntrada(a.id())).as("pode ter chegado: a oferta fica").isEqualTo("ofertada");
		assertThat(ofertasEmAberto()).isEqualTo(1);

		for (int i = 0; i < 4; i++) {
			voltaDaEspera(400);
		}
		assertThat(enviosPara(CLI)).as("incerta nunca é reenviada").isEqualTo(1);
		assertThat(enviadasAo(CLI2)).as("e o horário segue segurado para a Ana: a Bia não leva").isEmpty();
		assertThat(situacaoDaEntrada(b.id())).isEqualTo("ativa");

		// sem resposta, o pendente vence e a vaga passa à Bia; a Ana não recebe de novo o mesmo início
		relogio.avancar(Duration.ofMinutes(31));
		operacoesDaAgenda.expirarVencidos();
		voltaDaEspera(400);
		assertThat(ofertasRecebidas(CLI2)).hasSize(1);
		assertThat(enviosPara(CLI)).isEqualTo(1);
	}

	@Test
	void cag6_4_instancia_inexistente_404_na_evolution_nao_prende_o_horario_e_cura_depois() {
		long ana = conversaDe(CLI, "Ana");
		var a = entrar(ana, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		evo.falhar("sendtext", "404");

		lacoDaEspera.voltarEmCadaCliente();

		assertThat(ofertasEmAberto()).as("404 da Evolution: nada saiu, então nada fica segurando horário").isZero();
		assertThat(contarDaAgenda("agenda_ocupacao")).isZero();
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("ativa");
		assertThat(jdbc.sql("SELECT estado FROM agenda_envio WHERE tipo = 'oferta_da_espera'").query(String.class).single()).isEqualTo("falhou");
	}

	@Test
	void cag6_4_volta_depois_da_falha_com_a_evolution_de_volta_oferece_o_horario_a_quem_esperava() {
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		entrar(ana, dias(), periodos());
		entrar(bia, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		evo.roteiroDoSendText("400", "400");

		voltaDaEspera(400);
		voltaDaEspera(400);
		voltaDaEspera(400);

		List<String> paraAna = ofertasRecebidas(CLI);
		List<String> paraBia = ofertasRecebidas(CLI2);
		assertThat(paraAna.size() + paraBia.size()).as("com a Evolution de volta, alguém recebe a oferta: o horário não se perde").isGreaterThanOrEqualTo(1);
		assertThat(ofertasEmAberto()).isLessThanOrEqualTo(1);
	}
}
