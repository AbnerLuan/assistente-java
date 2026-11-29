package br.com.confirmia.assistente.atendimento.camadas;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.IaNaNuvem;
import br.com.confirmia.assistente.atendimento.nicho.RegrasDoNicho;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.ia.CamadasDaIa;

/**
 * Monta o contexto fixo de um número a partir das versões publicadas das camadas (spec I1): regras fixas, regras do segmento, instruções e base, na mesma ordem e com o
 * mesmo cache de sempre. É a única montagem: o pedido à IA e a prévia da equipe passam por aqui, então a prévia é o que a IA recebe (CAI3.3).
 */
@Component
@NoPerfilAtendimento
public class MontagemDoContexto {

	private final CamadasDaIa camadas;
	private final RegrasDoNicho regrasDoNicho;

	MontagemDoContexto(CamadasDaIa camadas, RegrasDoNicho regrasDoNicho) {
		this.camadas = camadas;
		this.regrasDoNicho = regrasDoNicho;
	}

	public ContextoDaIa montar(ConfigDoAtendimento.Config config) {
		var fixas = camadas.regrasFixasPublicadas();
		var segmento = regrasDoNicho.doNumeroComVersao(config);
		var system = IaNaNuvem.montarSystem(config, segmento == null ? null : segmento.texto(), fixas.texto());
		return new ContextoDaIa(system, fixas.versao(), segmento == null ? null : segmento.segmento(), segmento == null ? null : segmento.versao());
	}
}
