package br.com.confirmia.assistente.agenda;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code assistente.agenda.espera.*} (AG6): {@code prazoMin} é quanto a oferta da lista de espera segura o horário (5 a 240 minutos, padrão 30); {@code antecedenciaMin}, a antecedência mínima
 * para ofertar (0 a 10080, padrão 120: horário a menos de 2 h não é ofertado); {@code validadeDias}, quantos dias a entrada espera (1 a 90, padrão 30). Fora disso a subida cai sem citar o valor.
 */
@ConfigurationProperties("assistente.agenda.espera")
public record PropriedadesDaEspera(int prazoMin, int antecedenciaMin, int validadeDias) {

	public static final int PRAZO_MIN = 5;
	public static final int PRAZO_MAX = 240;
	public static final int ANTECEDENCIA_MAX = 10080;
	public static final int VALIDADE_MIN = 1;
	public static final int VALIDADE_MAX = 90;

	@ConstructorBinding
	public PropriedadesDaEspera(@DefaultValue("30") int prazoMin, @DefaultValue("120") int antecedenciaMin, @DefaultValue("30") int validadeDias) {
		if (prazoMin < PRAZO_MIN || prazoMin > PRAZO_MAX) {
			throw new IllegalArgumentException("assistente.agenda.espera.prazo-min precisa ser de " + PRAZO_MIN + " a " + PRAZO_MAX);
		}
		if (antecedenciaMin < 0 || antecedenciaMin > ANTECEDENCIA_MAX) {
			throw new IllegalArgumentException("assistente.agenda.espera.antecedencia-min precisa ser de 0 a " + ANTECEDENCIA_MAX);
		}
		if (validadeDias < VALIDADE_MIN || validadeDias > VALIDADE_MAX) {
			throw new IllegalArgumentException("assistente.agenda.espera.validade-dias precisa ser de " + VALIDADE_MIN + " a " + VALIDADE_MAX);
		}
		this.prazoMin = prazoMin;
		this.antecedenciaMin = antecedenciaMin;
		this.validadeDias = validadeDias;
	}

	public static PropriedadesDaEspera padrao() {
		return new PropriedadesDaEspera(30, 120, 30);
	}
}
