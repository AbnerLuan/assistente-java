package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.Indicadores;
import br.com.confirmia.assistente.agenda.IndicadoresDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A agenda nos indicadores do cliente (AG8, DG8.4 e DG8.5): a seção do painel, as linhas do CSV da O4 e o bloco do relatório mensal. Só com a função ligada (o portão do cliente); sem ela,
 * nada sai e o que vinha antes continua idêntico.
 */
@Component
@NoPerfilAtendimento
public class AgendaNosIndicadores {

	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final IndicadoresDaAgenda indicadores;
	private final ForaDoHorarioDoNumero foraDoHorario;
	private final Clock relogio;

	AgendaNosIndicadores(PortaoDaAgenda portao, ConsultasDaAgenda consultas, IndicadoresDaAgenda indicadores, ForaDoHorarioDoNumero foraDoHorario,
			Clock relogio) {
		this.portao = portao;
		this.consultas = consultas;
		this.indicadores = indicadores;
		this.foraDoHorario = foraDoHorario;
		this.relogio = relogio;
	}

	/** A função está ligada para o cliente (e a chave geral também)? */
	public boolean ligada() {
		return portao.valeParaCliente();
	}

	/**
	 * O relatório mostra o bloco da agenda (AG8, DG8.5)? Só com a chave geral ligada e movimento da agenda no período (as tabelas só ganham linha enquanto a função está ligada), então um
	 * período anterior à função, ou sem nenhum evento, não ganha a chave. Limitação: o histórico de {@code equipe.funcao_do_cliente} não se lê aqui (a camada da equipe não se abre dentro da
	 * sessão do cliente que gera o relatório), então um período com a função ligada e sem nenhum evento também fica sem o bloco.
	 */
	public boolean noPeriodo(LocalDate de, LocalDate ate) {
		return portao.chaveLigada() && indicadores.temMovimento(de, ate);
	}

	/** O dia de hoje no fuso da agenda do cliente; vazio sem agenda ou com o portão fechado. */
	public Optional<LocalDate> hoje() {
		if (!ligada()) {
			return Optional.empty();
		}
		try {
			return Optional.of(relogio.instant().atZone(ZoneId.of(consultas.agenda().fuso())).toLocalDate());
		}
		catch (ErroDaAgenda semAgenda) {
			return Optional.empty();
		}
	}

	/** Os indicadores de todas as agendas do cliente somados, no período (datas do fuso da agenda, inclusivas). */
	public Indicadores calcular(LocalDate de, LocalDate ate) {
		return indicadores.calcular(null, de, ate, foraDoHorario.regra());
	}

	/** O período já em tela, com os números. */
	public IndicadoresDaAgendaOut secao(LocalDate de, LocalDate ate) {
		return IndicadoresDaAgendaOut.de(de.toString(), ate.toString(), (int) java.time.temporal.ChronoUnit.DAYS.between(de, ate) + 1, calcular(de, ate));
	}

	/** As linhas da agenda para o CSV da O4 (depois de uma linha em branco): {@code agenda;indicador;detalhe;valor}. Vazio sem a função ligada. */
	public List<List<Object>> linhasDoCsv(LocalDate de, LocalDate ate) {
		if (!ligada() || hoje().isEmpty()) {
			return List.of();
		}
		Indicadores i = calcular(de, ate);
		var linhas = new ArrayList<List<Object>>();
		linhas.add(List.of("agenda", "indicador", "detalhe", "valor"));
		porOrigem(linhas, "marcados", i.marcados());
		linhas.add(linha("marcados_ia_fora_do_horario", "total", i.foraDoHorario().total()));
		linhas.add(linha("marcados_ia_fora_do_horario", "percentual", i.foraDoHorario().percentual()));
		linhas.add(linha("marcados_ia_fora_do_horario", "feriado", i.foraDoHorario().feriado()));
		linhas.add(linha("marcados_ia_fora_do_horario", "fim_de_semana", i.foraDoHorario().fimDeSemana()));
		linhas.add(linha("marcados_ia_fora_do_horario", "noite", i.foraDoHorario().noite()));
		porOrigem(linhas, "remarcados", i.remarcados());
		porOrigem(linhas, "cancelados", i.cancelados());
		linhas.add(linha("expirados", "", i.expirados()));
		linhas.add(linha("confirmacao", "pedidas", i.confirmacao().pedidas()));
		linhas.add(linha("confirmacao", "confirmadas", i.confirmacao().confirmadas()));
		linhas.add(linha("confirmacao", "taxa", i.confirmacao().taxa()));
		linhas.add(linha("faltas", "atendidos", i.faltas().atendidos()));
		linhas.add(linha("faltas", "faltas", i.faltas().faltas()));
		linhas.add(linha("faltas", "taxa", i.faltas().taxa()));
		linhas.add(linha("faltas", "sem_registro", i.faltas().semRegistro()));
		linhas.add(linha("recuperados_pela_espera", "", i.recuperadosPelaEspera()));
		for (var o : i.ocupacao()) {
			linhas.add(linha("ocupacao_minutos_de_expediente", o.nome(), o.minutosDeExpediente()));
			linhas.add(linha("ocupacao_minutos_ocupados", o.nome(), o.minutosOcupados()));
			linhas.add(linha("ocupacao_percentual", o.nome(), o.percentual()));
		}
		return linhas;
	}

	private static void porOrigem(List<List<Object>> linhas, String indicador, Indicadores.PorOrigem o) {
		linhas.add(linha(indicador, "ia", o.ia()));
		linhas.add(linha(indicador, "painel", o.painel()));
		linhas.add(linha(indicador, "grupo", o.grupo()));
	}

	private static List<Object> linha(String indicador, String detalhe, @Nullable Object valor) {
		return java.util.Arrays.asList("agenda", indicador, detalhe, valor);
	}
}
