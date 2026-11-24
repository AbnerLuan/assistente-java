package br.com.confirmia.assistente.atendimento.indicadores;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.indicadores.CalculoDosIndicadores.Celula;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O CSV dos indicadores (indicadores.py:700-753), byte a byte com o do Python (D8 da spec 15): BOM, {@code ;} entre as células,
 * {@code \r\n} no fim de cada linha, vírgula decimal com uma casa (meio-par, pelo valor binário exato) e escape de fórmula. Sem
 * telefone nem jid: o número vai pelo apelido.
 */
@Component
@NoPerfilAtendimento
public class CsvDosIndicadores {

	public static final List<String> COLUNAS = List.of("dia", "numero", "conversas_atendidas", "contatos_novos", "mensagens_recebidas",
			"rodadas", "respondidas_ia", "respondidas_colaborador", "sem_resposta", "fora_do_horario", "transferencias",
			"primeira_resposta_mediana_s", "primeira_resposta_p90_s", "espera_transferencia_mediana_s", "espera_transferencia_p90_s");

	/** Começo que o Excel lê como fórmula (injeção de fórmula em CSV). */
	private static final String INICIO_DE_FORMULA = "=+-@\t\r";

	private final CalculoDosIndicadores calculo;
	private final SaudeESombra saudeESombra;

	CsvDosIndicadores(CalculoDosIndicadores calculo, SaudeESombra saudeESombra) {
		this.calculo = calculo;
		this.saudeESombra = saudeESombra;
	}

	/** {@code celula_csv}: nulo é vazio; real tem uma casa e vírgula; inteiro é o inteiro; texto escapa fórmula e separador. */
	public static String celula(Object valor) {
		if (valor == null) {
			return "";
		}
		if (valor instanceof Double real) {
			if (!Double.isFinite(real)) {
				return Double.isNaN(real) ? "nan" : real > 0 ? "inf" : "-inf";
			}
			String texto = new BigDecimal(real).setScale(1, RoundingMode.HALF_EVEN).toPlainString();
			// f"{-0.04:.1f}" é "-0.0": o sinal vem do float, não do valor arredondado
			if (Double.doubleToRawLongBits(real) < 0 && !texto.startsWith("-")) {
				texto = "-" + texto;
			}
			return texto.replace('.', ',');
		}
		if (valor instanceof Integer || valor instanceof Long) {
			return valor.toString();
		}
		String texto = valor.toString();
		if (!texto.isEmpty() && INICIO_DE_FORMULA.indexOf(texto.charAt(0)) >= 0) {
			texto = "'" + texto;
		}
		if (texto.indexOf(';') >= 0 || texto.indexOf('"') >= 0 || texto.indexOf('\n') >= 0 || texto.indexOf('\r') >= 0) {
			texto = "\"" + texto.replace("\"", "\"\"") + "\"";
		}
		return texto;
	}

	/** {@code csv}: o corpo em UTF-8, com BOM, para o Excel em português abrir direto. */
	public byte[] csv(Periodo periodo, Long numeroId) {
		var calc = calculo.calcular(periodo, numeroId);
		var numeros = saudeESombra.doFiltro(numeroId);
		var corpo = new StringBuilder("\uFEFF");
		escrever(corpo, new ArrayList<Object>(COLUNAS));
		for (LocalDate dia : calc.dias()) {
			for (var n : numeros) {
				Celula celula = calc.celulaDe(dia, n.id());
				var ambos = new ArrayList<>(celula.temposIa);
				ambos.addAll(celula.temposColaborador);
				var primeira = Estatistica.tempos(ambos);
				var espera = Estatistica.tempos(celula.esperas);
				escrever(corpo, java.util.Arrays.asList(dia.toString(), n.apelido(), celula.conversas.size(), celula.contatosNovos,
						celula.mensagens, celula.rodadas, celula.respondidasIa, celula.respondidasColaborador, celula.semResposta,
						celula.foraRodadas, celula.totalDeTransferencias(), primeira.medianaS(), primeira.p90S(), espera.medianaS(),
						espera.p90S()));
			}
		}
		return corpo.toString().getBytes(StandardCharsets.UTF_8);
	}

	private static void escrever(StringBuilder corpo, List<Object> linha) {
		for (int i = 0; i < linha.size(); i++) {
			if (i > 0) {
				corpo.append(';');
			}
			corpo.append(celula(linha.get(i)));
		}
		corpo.append("\r\n");
	}
}
