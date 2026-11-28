package br.com.confirmia.assistente.atendimento.relatorios;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.indicadores.CalculoDosIndicadores;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;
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
	private final ObjectProvider<NumerosDaVenda> venda;

	CalculoDoRelatorio(CalculoDosIndicadores calculo, ObjectProvider<NumerosDaVenda> venda) {
		this.calculo = calculo;
		this.venda = venda;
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

	/** O conteúdo ao vivo do período; {@code abertura} é o texto fixo do marco ({@code null} fora dos marcos). */
	@SuppressWarnings("NullAway") // sem número: todos os números do cliente, como a rota de indicadores
	public ConteudoDoRelatorio montar(Periodo periodo, @Nullable String abertura) {
		Map<String, Object> indicadores = calculo.indicadores(periodo, null);
		var numeros = new ConteudoDoRelatorio.Numeros(inteiro(grupo(indicadores, "volume"), "conversas_atendidas"),
				inteiro(grupo(indicadores, "fora_do_horario"), "rodadas"), inteiro(grupo(indicadores, "fora_do_horario"), "respondidas"),
				mediana(indicadores), inteiro(grupo(indicadores, "transferencias"), "total"), inteiro(grupo(indicadores, "volume"), "contatos_novos"));
		NumerosDaVenda leitor = venda.getIfAvailable();
		return new ConteudoDoRelatorio(periodo.desde().toString(), periodo.ate().toString(), periodo.dias(), abertura, numeros,
				leitor == null ? null : leitor.retomadas(periodo), leitor == null ? null : leitor.proximosPassos(periodo), mapaDeHora(indicadores));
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
