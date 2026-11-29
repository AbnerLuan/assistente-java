package br.com.confirmia.assistente.atendimento.relatorios;

import java.time.LocalDate;

import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;

/**
 * Os três marcos do teste (spec R, D5): sempre o acumulado desde o dia 1, e emitidos na manhã seguinte ao último dia, para o dia estar fechado. O texto de abertura é
 * fixo e curto; o do dia 3 é a frase do playbook, completada na tela com os números.
 */
public enum Marco {

	DIA_3("teste_d3", 3, "Dia 3 do teste", "Os primeiros dias do Deu Retorno no seu negócio."),
	DIA_10("teste_d10", 10, "Dia 10 do teste", "Dez dias de teste: o que o Deu Retorno já fez por você."),
	DIA_20("teste_d20", 20, "Dia 20 do teste", "Vinte dias de teste: o resultado do Deu Retorno no seu negócio.");

	private final String tipo;
	private final int dias;
	private final String titulo;
	private final String abertura;

	Marco(String tipo, int dias, String titulo, String abertura) {
		this.tipo = tipo;
		this.dias = dias;
		this.titulo = titulo;
		this.abertura = abertura;
	}

	/** O valor de {@code relatorio_emitido.tipo}. */
	public String tipo() {
		return tipo;
	}

	public String titulo() {
		return titulo;
	}

	public String abertura() {
		return abertura;
	}

	/** O período do marco: do início do teste (dia 1) até o dia 3, 10 ou 20 dele (a spec R, D5). */
	public Periodo periodo(LocalDate inicioDoTeste) {
		return new Periodo(inicioDoTeste, inicioDoTeste.plusDays(dias - 1L));
	}

	/** O dia a partir do qual o marco pode ser emitido (o seguinte ao último dia do período, na hora configurada). */
	public LocalDate emitirAPartirDe(LocalDate inicioDoTeste) {
		return inicioDoTeste.plusDays(dias);
	}
}
