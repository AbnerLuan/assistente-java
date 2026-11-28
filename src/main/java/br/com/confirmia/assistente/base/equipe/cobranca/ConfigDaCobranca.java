package br.com.confirmia.assistente.base.equipe.cobranca;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A configuração da régua de cobrança (spec A, D4 e D5; ADR-010): o modo ({@code desligada} por padrão, {@code simulacao}, {@code ativa}), o intervalo, os dias para suspender e para
 * cancelar e a antecedência do aviso de fim do teste. Nenhum preço mora aqui (D15): o preço é do banco.
 */
@Component
@NoPerfilAtendimento
public class ConfigDaCobranca {

	/** O modo da régua. */
	public enum Modo {
		DESLIGADA, SIMULACAO, ATIVA
	}

	private final Modo modo;
	private final int diasParaSuspender;
	private final int diasParaCancelar;
	private final int avisoFimDoTesteDias;

	ConfigDaCobranca(@Value("${assistente.cobranca.regua.modo:desligada}") String modo,
			@Value("${assistente.cobranca.regua.dias-para-suspender:5}") int diasParaSuspender,
			@Value("${assistente.cobranca.regua.dias-para-cancelar:15}") int diasParaCancelar,
			@Value("${assistente.cobranca.regua.aviso-fim-do-teste-dias:3}") int avisoFimDoTesteDias) {
		this.modo = switch (modo.strip().toLowerCase(java.util.Locale.ROOT)) {
			case "ativa" -> Modo.ATIVA;
			case "simulacao" -> Modo.SIMULACAO;
			case "desligada" -> Modo.DESLIGADA;
			default -> throw new IllegalStateException("assistente.cobranca.regua.modo inválido: use desligada, simulacao ou ativa");
		};
		if (diasParaSuspender < 1 || diasParaCancelar <= diasParaSuspender) {
			throw new IllegalStateException("assistente.cobranca.regua: dias-para-suspender >= 1 e dias-para-cancelar maior que ele");
		}
		this.diasParaSuspender = diasParaSuspender;
		this.diasParaCancelar = diasParaCancelar;
		this.avisoFimDoTesteDias = avisoFimDoTesteDias;
	}

	public Modo modo() {
		return modo;
	}

	public EstadoDaAssinatura.Regras regras() {
		return new EstadoDaAssinatura.Regras(diasParaSuspender, diasParaCancelar);
	}

	public int avisoFimDoTesteDias() {
		return avisoFimDoTesteDias;
	}
}
