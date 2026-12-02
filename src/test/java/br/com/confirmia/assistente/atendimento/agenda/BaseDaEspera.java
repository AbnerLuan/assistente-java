package br.com.confirmia.assistente.atendimento.agenda;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.Entrada;
import br.com.confirmia.assistente.agenda.ListaDeEspera;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeEspera;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.agenda.Periodo;
import br.com.confirmia.assistente.agenda.Tipo;

/**
 * Base dos testes da AG6 (lista de espera): a agenda da {@link BaseDaConfirmacao} com a lista de espera ligada e o relógio na quinta 15/10/2026 às 17:00 (São Paulo). O horário que abre é
 * a quinta 22/10 às 15:00 com a Carla (o Corte de 60 min). O laço é chamado à mão; a Evolution é a falsa do loopback: nenhum WhatsApp real.
 */
public abstract class BaseDaEspera extends BaseDaConfirmacao {

	protected static final String CLI4 = "5542999990004@s.whatsapp.net";
	protected static final String CLI5 = "5542999990005@s.whatsapp.net";

	@Autowired
	protected ListaDeEspera espera;
	@Autowired
	protected LacoDaListaDeEspera lacoDaEspera;

	@BeforeEach
	void ligarAListaDeEspera() {
		semearAg("UPDATE agenda SET lista_de_espera = true WHERE id = 1");
	}

	/**
	 * O ouvinte de {@code CompromissoMudou} confere as entradas numa thread à parte: antes de o próximo teste truncar o banco, espera essa conferência acabar (o TRUNCATE e uma conferência em
	 * andamento podem travar um no outro).
	 */
	@AfterEach
	void esperarAConferencia() throws InterruptedException {
		for (int i = 0; i < 60; i++) {
			long emAndamento = jdbc
					.sql("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND pid <> pg_backend_pid() AND state <> 'idle' "
							+ "AND query ILIKE '%agenda_%'")
					.query(Long.class).single();
			if (emAndamento == 0) {
				return;
			}
			Thread.sleep(50);
		}
	}

	/** A quinta 22/10/2026 em São Paulo. */
	protected static Instant quintaProxima(int hora, int minuto) {
		return emSp(22, hora, minuto);
	}

	protected Entrada entrar(long conversaId, Set<DayOfWeek> dias, Set<Periodo> periodos) {
		relogio.avancar(Duration.ofSeconds(1));
		return espera.entrar(new PedidoDeEspera(1, 1, null, conversaId, dias, periodos, Origem.PAINEL));
	}

	protected static Set<DayOfWeek> dias(DayOfWeek... dias) {
		return dias.length == 0 ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(List.of(dias));
	}

	protected static Set<Periodo> periodos(Periodo... periodos) {
		return periodos.length == 0 ? EnumSet.noneOf(Periodo.class) : EnumSet.copyOf(List.of(periodos));
	}

	/** Um compromisso marcado de outra pessoa no horário (o que depois será cancelado e abrirá a vaga). */
	protected long ocupar(Instant inicio) {
		return operacoesDaAgenda.marcar(new PedidoDeMarcacao(1, 1L, null, inicio, null, Map.of(Tipo.PROFISSIONAL, 1L),
				new PedidoDeMarcacao.Contato(null, "Ocupante", "5542988880000"), Origem.PAINEL, false, false, "", null, Autor.painel(7))).id();
	}

	/** Cancela o compromisso (a equipe) e abre a vaga. */
	protected void liberar(long compromissoId) {
		operacoesDaAgenda.cancelar(compromissoId, Autor.painel(7));
	}

	protected String situacaoDaEntrada(long esperaId) {
		return jdbc.sql("SELECT situacao FROM agenda_espera WHERE id = ?").param(esperaId).query(String.class).single();
	}

	protected long ofertasEmAberto() {
		return jdbc.sql("SELECT count(*) FROM agenda_compromisso WHERE situacao = 'pendente' AND wa_msg_id LIKE 'espera:%'").query(Long.class).single();
	}

	protected long vagasPendentes() {
		return jdbc.sql("SELECT count(*) FROM agenda_vaga WHERE processada_em IS NULL").query(Long.class).single();
	}

	/** Anda o relógio {@code segundos} e dá uma volta da lista de espera; devolve quantas ofertas saíram. */
	protected int voltaDaEspera(long segundos) {
		relogio.avancar(Duration.ofSeconds(segundos));
		return lacoDaEspera.voltarEmCadaCliente();
	}

	/** As mensagens da oferta que o contato recebeu. */
	protected List<String> ofertasRecebidas(String jid) {
		return enviadasAo(jid).stream().filter(t -> t.startsWith("Abriu um horário")).toList();
	}
}
