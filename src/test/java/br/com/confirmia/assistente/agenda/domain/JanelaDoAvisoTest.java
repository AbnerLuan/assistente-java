package br.com.confirmia.assistente.agenda.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;

/** C8 (terceira volta da AG5): a hora do aviso "sem confirmação" é validada contra a janela de envio configurada, não contra 08:00 a 20:00 fixos. */
class JanelaDoAvisoTest {

	private static Agenda comAviso(String hora) {
		var a = Agenda.padrao("Agenda", "America/Sao_Paulo", "{}");
		return new Agenda(a.id(), a.nome(), a.fuso(), a.expedienteJson(), a.ativa(), a.modoIa(), a.antecedenciaMin(), a.horizonteDias(), a.passoMin(),
				a.ofertas(),
				a.maxFuturosPorContato(), a.iaAlteraAteHoras(), a.distribuicao(), a.sugerirAposFaltas(), a.pendenteValidadeMin(), a.confirmacaoAtiva(),
				a.confirmacaoHora(), a.lembreteMinAntes(), a.listaDeEspera(), a.textoConfirmacao(), a.textoLembrete(), hora);
	}

	private static Map<String, String> erros(String hora, LocalTime inicio, LocalTime fim) {
		try {
			ValidacaoDaAgenda.validar(comAviso(hora), null, inicio, fim);
			return Map.of();
		}
		catch (ErrosDeValidacao erro) {
			return erro.campos();
		}
	}

	@Test
	void com_a_janela_de_09_as_18_so_cabem_as_horas_de_09_00_a_17_59() {
		var inicio = LocalTime.of(9, 0);
		var fim = LocalTime.of(18, 0);
		assertThat(erros("08:30", inicio, fim)).containsKey("aviso_sem_confirmacao_hora");
		assertThat(erros("08:59", inicio, fim)).containsKey("aviso_sem_confirmacao_hora");
		assertThat(erros("18:00", inicio, fim)).containsKey("aviso_sem_confirmacao_hora");
		assertThat(erros("19:30", inicio, fim).get("aviso_sem_confirmacao_hora")).contains("09:00").contains("17:59");
		assertThat(erros("09:00", inicio, fim)).isEmpty();
		assertThat(erros("17:59", inicio, fim)).isEmpty();
	}

	@Test
	void a_janela_padrao_segue_sendo_08_00_a_19_59() {
		assertThat(erros("07:59", ValidacaoDaAgenda.JANELA_INICIO_PADRAO, ValidacaoDaAgenda.JANELA_FIM_PADRAO)).containsKey("aviso_sem_confirmacao_hora");
		assertThat(erros("19:59", ValidacaoDaAgenda.JANELA_INICIO_PADRAO, ValidacaoDaAgenda.JANELA_FIM_PADRAO)).isEmpty();
		assertThat(erros("20:00", ValidacaoDaAgenda.JANELA_INICIO_PADRAO, ValidacaoDaAgenda.JANELA_FIM_PADRAO)).containsKey("aviso_sem_confirmacao_hora");
	}
}
