package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Periodo;

/**
 * CAG6.1: com o horário de quinta 15:00 liberado e duas entradas (A: só terças; B: quintas à tarde, chegou depois), a oferta vai só a B, com a mensagem e o horário segurado como pendente.
 * Também: a entrada que serve é a primeira da ordem de chegada; o contato de conversa de outra entrada não recebe nada; o pendente leva a chave da oferta.
 */
class OfertaDaEsperaTest extends BaseDaEspera {

	@Test
	void cag6_1_a_oferta_vai_so_a_quem_a_preferencia_serve() {
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		var a = entrar(ana, dias(DayOfWeek.TUESDAY), periodos());
		var b = entrar(bia, dias(DayOfWeek.THURSDAY), periodos(Periodo.TARDE));
		long ocupante = ocupar(quintaProxima(15, 0));
		liberar(ocupante);
		assertThat(vagasPendentes()).as("o cancelamento abriu a vaga").isEqualTo(1);

		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);

		assertThat(ofertasRecebidas(CLI2)).hasSize(1);
		assertThat(ofertasRecebidas(CLI2).getFirst()).startsWith("Abriu um horário de Corte quinta").contains("22/10").contains("15:00")
				.endsWith("Quer que eu marque para você?");
		assertThat(enviadasAo(CLI)).as("A só quer terças").isEmpty();
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("ativa");
		assertThat(situacaoDaEntrada(b.id())).isEqualTo("ofertada");
		var oferta = jdbc.sql("SELECT situacao, origem, conversa_id, wa_msg_id, pendente_ate FROM agenda_compromisso WHERE wa_msg_id LIKE 'espera:%'").query()
				.singleRow();
		assertThat(oferta.get("situacao")).isEqualTo("pendente");
		assertThat(oferta.get("origem")).isEqualTo("ia");
		assertThat(((Number) oferta.get("conversa_id")).longValue()).isEqualTo(bia);
		assertThat((String) oferta.get("wa_msg_id")).startsWith("espera:" + b.id() + ":");
		assertThat(contarDaAgenda("agenda_ocupacao")).as("o pendente segura o horário no banco").isEqualTo(1);
		assertThat(vagasPendentes()).as("a vaga fica para a próxima volta enquanto a oferta vale").isLessThanOrEqualTo(1);
	}

	@Test
	void cag6_1_a_primeira_da_ordem_de_chegada_que_serve_leva_a_oferta() {
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		entrar(ana, dias(), periodos());
		entrar(bia, dias(DayOfWeek.THURSDAY), periodos());
		liberar(ocupar(quintaProxima(15, 0)));

		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);

		assertThat(ofertasRecebidas(CLI)).hasSize(1);
		assertThat(enviadasAo(CLI2)).isEmpty();
	}

	@Test
	void cag6_1_horario_a_menos_de_duas_horas_nao_e_ofertado() {
		long ana = conversaDe(CLI, "Ana");
		entrar(ana, dias(), periodos());
		// o horário que abre começa às 18:00 de hoje (quinta, 15/10): faltam 1 h
		liberar(ocupar(emSp(15, 18, 0)));
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isZero();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(ofertasEmAberto()).isZero();
		assertThat(vagasPendentes()).as("a vaga fora do alcance é descartada").isZero();
	}
}
