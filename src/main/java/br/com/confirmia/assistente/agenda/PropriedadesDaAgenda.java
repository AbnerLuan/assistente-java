package br.com.confirmia.assistente.agenda;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code assistente.agenda.*}. {@code ativo} é a chave geral (padrão desligada): com ela desligada, o atendimento é o de sempre. {@code retencaoDias} é o prazo do que a agenda guarda
 * depois do fim do compromisso (30 a 3650); fora disso a subida cai sem citar o valor.
 */
@ConfigurationProperties("assistente.agenda")
public record PropriedadesDaAgenda(boolean ativo, int retencaoDias) {

	public static final int RETENCAO_MIN = 30;
	public static final int RETENCAO_MAX = 3650;

	/** A forma que o Spring liga: o prazo chega como texto e só 1 a 4 dígitos valem, para a mensagem de erro nunca citar o valor (nem o que a conversão para número citaria). */
	@ConstructorBinding
	public PropriedadesDaAgenda(@DefaultValue("false") boolean ativo, @DefaultValue("365") String retencaoDias) {
		this(ativo, lerDias(retencaoDias));
	}

	private static int lerDias(String texto) {
		String limpo = texto == null ? "" : texto.strip();
		if (!limpo.matches("[0-9]{1,4}")) {
			throw new IllegalArgumentException("assistente.agenda.retencao-dias precisa ser um número de dias de " + RETENCAO_MIN + " a " + RETENCAO_MAX);
		}
		return Integer.parseInt(limpo);
	}

	public PropriedadesDaAgenda {
		if (retencaoDias < RETENCAO_MIN || retencaoDias > RETENCAO_MAX) {
			throw new IllegalArgumentException("assistente.agenda.retencao-dias precisa ser um número de dias de " + RETENCAO_MIN + " a " + RETENCAO_MAX);
		}
	}
}
