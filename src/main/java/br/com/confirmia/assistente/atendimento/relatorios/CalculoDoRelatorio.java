package br.com.confirmia.assistente.atendimento.relatorios;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.agenda.AgendaNosIndicadores;
import br.com.confirmia.assistente.atendimento.agenda.IndicadoresDaAgendaOut;
import br.com.confirmia.assistente.atendimento.indicadores.CalculoDosIndicadores;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;
import br.com.confirmia.assistente.atendimento.relatorios.ConteudoDoRelatorio.AgendaDoRelatorio;
import br.com.confirmia.assistente.atendimento.relatorios.ConteudoDoRelatorio.ContaEmReais;
import br.com.confirmia.assistente.atendimento.relatorios.ConteudoDoRelatorio.ProximosPassos;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * Monta o conteúdo do relatório (spec R, D4): a mesma conta dos indicadores da spec 15 ({@link CalculoDosIndicadores}, sob o RLS do cliente do contexto), sem SQL novo
 * de agregação, e só números (D12). Os blocos de retomadas e próximos passos vêm do {@link NumerosDaVenda}, quando existe um, senão ficam {@code null}.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.relatorios.ativo", havingValue = "true")
public class CalculoDoRelatorio {

	/** A versão da conta guardada com cada relatório emitido: sobe quando a forma de calcular muda. */
	public static final int VERSAO_DO_CALCULO = 1;

	private final CalculoDosIndicadores calculo;
	/** O teto do total em centavos: o maior inteiro que o JavaScript do painel representa sem perder precisão. */
	static final long TETO_DO_TOTAL_CENTAVOS = 9_007_199_254_740_991L;

	private final ObjectProvider<NumerosDaVenda> venda;
	private final ObjectProvider<ConfigDoRelatorio> config;
	private final AgendaNosIndicadores agenda;

	CalculoDoRelatorio(CalculoDosIndicadores calculo, ObjectProvider<NumerosDaVenda> venda, ObjectProvider<ConfigDoRelatorio> config,
			AgendaNosIndicadores agenda) {
		this.calculo = calculo;
		this.venda = venda;
		this.config = config;
		this.agenda = agenda;
	}

	/** O período pedido, com as regras e o 422 da spec 15 (desde depois de ate, mais de 90 dias, data inválida); sem as datas, os últimos 7 dias. */
	public Periodo periodo(String desde, String ate) {
		try {
			// Sem datas, os 7 dias que terminam ontem (hoje ainda não fechou), no fuso da instalação (o do Clock)
			// o parâmetro de consulta ausente chega nulo apesar do tipo
			boolean semDatas = Objects.toString(desde, "").isBlank() && Objects.toString(ate, "").isBlank();
			Periodo periodo = PeriodoDosIndicadores.periodo(desde, ate, semDatas ? calculo.hoje().minusDays(1) : calculo.hoje());
			PeriodoDosIndicadores.conferirExtremos(periodo, false);
			PeriodoDosIndicadores.anterior(periodo);
			return periodo;
		}
		catch (PeriodoDosIndicadores.PeriodoInvalido invalido) {
			throw new ErroHttp(422, Objects.requireNonNullElse(invalido.getMessage(), "período inválido"));
		}
	}

	/**
	 * O conteúdo ao vivo do período; {@code abertura} é o texto fixo do marco ({@code null} fora dos marcos). {@code comConta} só é verdadeiro no relatório do dia 20 e na
	 * prévia (spec R, D7): nos outros marcos e no mensal o bloco da conta em reais não existe.
	 */
	public ConteudoDoRelatorio montar(Periodo periodo, @Nullable String abertura, boolean comConta) {
		return montar(periodo, abertura, comConta, null);
	}

	/**
	 * Como {@link #montar(Periodo, String, boolean)}, só de um número quando {@code numeroId} vem (spec O, O7, CAO7.3: a prévia por número). Num número só, as retomadas, os próximos
	 * passos e a conta em reais não vêm (são do cliente, não do número): a tela esconde os blocos.
	 */
	@SuppressWarnings("NullAway") // sem número: todos os números do cliente, como a rota de indicadores
	public ConteudoDoRelatorio montar(Periodo periodo, @Nullable String abertura, boolean comConta, @Nullable Long numeroId) {
		Map<String, Object> indicadores = calculo.indicadores(periodo, numeroId);
		var numeros = new ConteudoDoRelatorio.Numeros(inteiro(grupo(indicadores, "volume"), "conversas_atendidas"),
				inteiro(grupo(indicadores, "fora_do_horario"), "rodadas"), inteiro(grupo(indicadores, "fora_do_horario"), "respondidas"),
				mediana(indicadores), inteiro(grupo(indicadores, "transferencias"), "total"), inteiro(grupo(indicadores, "volume"), "contatos_novos"));
		NumerosDaVenda leitor = numeroId == null ? venda.getIfAvailable() : null;
		ProximosPassos proximosPassos = leitor == null ? null : leitor.proximosPassos(periodo);
		ConfigDoRelatorio valores = comConta && numeroId == null ? config.getIfAvailable() : null;
		ContaEmReais conta = null;
		String motivo = null;
		if (valores != null) {
			if (proximosPassos == null) {
				motivo = ConteudoDoRelatorio.SEM_PROXIMO_PASSO;
			}
			else {
				Optional<Long> valor = valores.valorMedioCentavos();
				if (valor.isPresent()) {
					conta = conta(proximosPassos, valor.get(), numeros.foraDoHorarioRespondidas());
				}
				else {
					motivo = ConteudoDoRelatorio.SEM_VALOR_MEDIO;
				}
			}
		}
		return new ConteudoDoRelatorio(periodo.desde().toString(), periodo.ate().toString(), periodo.dias(), abertura, numeros,
				leitor == null ? null : leitor.retomadas(periodo), proximosPassos, mapaDeHora(indicadores), conta, motivo,
				numeroId == null ? blocoDaAgenda(periodo) : null);
	}

	/** O bloco da agenda (spec AG8, DG8.5): só do cliente inteiro e só se a função estava ligada no período; senão {@code null} e o relatório é o de sempre. */
	private @Nullable AgendaDoRelatorio blocoDaAgenda(Periodo periodo) {
		if (!agenda.noPeriodo(periodo.desde(), periodo.ate())) {
			return null;
		}
		var i = IndicadoresDaAgendaOut.de(periodo.desde().toString(), periodo.ate().toString(), periodo.dias(),
				agenda.calcular(periodo.desde(), periodo.ate()));
		return new AgendaDoRelatorio(i.marcados(), i.foraDoHorario(), i.faltas(), i.recuperadosPelaEspera());
	}

	/** Avaliações (marcadas e pré-agendadas) × valor médio, em centavos, sem estourar o {@code long} (nem a precisão do painel): acima do teto, o teto. */
	static ContaEmReais conta(ProximosPassos proximosPassos, long valorMedioCentavos, long foraDoHorario) {
		long avaliacoes = Math.addExact(proximosPassos.marcados(), proximosPassos.preAgendados());
		long total;
		try {
			total = Math.min(Math.multiplyExact(avaliacoes, valorMedioCentavos), TETO_DO_TOTAL_CENTAVOS);
		}
		catch (ArithmeticException estouro) {
			total = TETO_DO_TOTAL_CENTAVOS;
		}
		return new ContaEmReais(avaliacoes, valorMedioCentavos, total, foraDoHorario);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> grupo(Map<String, Object> pai, String chave) {
		return (Map<String, Object>) Objects.requireNonNull(pai.get(chave), chave);
	}

	private static long inteiro(Map<String, Object> mapa, String chave) {
		return ((Number) Objects.requireNonNull(mapa.get(chave), chave)).longValue();
	}

	private static @Nullable Double mediana(Map<String, Object> indicadores) {
		Map<String, Object> primeira = grupo(grupo(indicadores, "tempos"), "primeira_resposta");
		return primeira.get("mediana_s") instanceof Number n ? n.doubleValue() : null;
	}

	/** O mapa 7 (dia da semana) x 24 (hora): só contagens de mensagens recebidas. */
	private static List<List<Integer>> mapaDeHora(Map<String, Object> indicadores) {
		int[][] mapa = (int[][]) Objects.requireNonNull(indicadores.get("mapa_hora"));
		var saida = new ArrayList<List<Integer>>();
		for (int[] linha : mapa) {
			var horas = new ArrayList<Integer>();
			for (int contagem : linha) {
				horas.add(contagem);
			}
			saida.add(List.copyOf(horas));
		}
		return List.copyOf(saida);
	}
}
