package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.BaseDaAtivacao;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.numeros.NumeroCriado;

/** Spec I3: com {@code assistente.modelo-de-nicho.ativo} desligado (o padrão) o agente não nasce, nem na aprovação nem ao criar o número. */
@Timeout(300)
class NascimentoComChaveDesligadaTest extends BaseDaAtivacao {

	@Autowired
	private ApplicationEventPublisher eventos;

	@Test
	void sem_a_chave_do_nicho_o_agente_nao_nasce() {
		var p = novoPendente("ana" + System.nanoTime() + "@exemplo.com.br");
		preencherEEnviar(p, "Aurora");
		PostgresDeTeste.compartilhado().semearComoDono(p.clienteId(),
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (7901, 'desl-1', 'N', false, true, 'conectado', now())");
		assertThat(status(aprovar(p.clienteId()))).isEqualTo(200);
		ForaDoContexto.executar(() -> ContextoDoCliente.executar(new IdDoCliente(p.clienteId()), () -> eventos.publishEvent(new NumeroCriado(7901))));
		var c = linhasNoCliente(p.clienteId(), "SELECT nicho, ia_instrucoes, ia_base FROM atendimento_config WHERE numero_id = 7901").getFirst();
		assertThat(c.get("nicho")).isNull();
		assertThat(c.get("ia_instrucoes")).isNull();
		assertThat(c.get("ia_base")).isNull();
	}
}
