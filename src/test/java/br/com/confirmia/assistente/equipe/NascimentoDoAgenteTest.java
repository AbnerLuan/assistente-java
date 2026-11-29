package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.atendimento.nicho.AgenteDoNumero;
import br.com.confirmia.assistente.atendimento.nicho.AplicacaoDoModelo;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.equipe.ia.CamadasDaIa;
import br.com.confirmia.assistente.base.teste.BaseDaAtivacao;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.numeros.NumeroCriado;

/**
 * Spec I3 (CAI3.1): o agente do número nasce do modelo publicado do segmento do cliente. Na aprovação, os números que o cliente já tem; depois, cada número criado. Copia o que
 * está vazio (nunca sobrescreve o que o cliente escreveu), grava a versão, deixa a retomada desligada e não toca em quem não tem segmento (a instalação) nem em quem já tem nicho.
 */
@TestPropertySource(properties = {"assistente.modelo-de-nicho.ativo=true", "assistente.retomada.ativo=true"})
@Timeout(300)
class NascimentoDoAgenteTest extends BaseDaAtivacao {

	private static long proximoNumero = 7100;

	@Autowired
	private CamadasDaIa camadas;
	@Autowired
	private ApplicationEventPublisher eventos;
	@MockitoSpyBean
	private AplicacaoDoModelo aplicacao;
	@MockitoSpyBean
	private AgenteDoNumero agente;

	private Pendente pendenteEnviado() {
		var p = novoPendente("ana" + System.nanoTime() + "@exemplo.com.br");
		preencherEEnviar(p, "Aurora");
		return p;
	}

	/** Um número do cliente, sem configuração (como logo depois de criado, antes do evento). */
	private long semearNumero(long cliente, String... extras) {
		long id = ++proximoNumero;
		PostgresDeTeste.compartilhado().semearComoDono(cliente, "INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + id
				+ ", 'nasc-" + id + "', 'N', false, true, 'conectado', now())");
		for (String extra : extras) {
			PostgresDeTeste.compartilhado().semearComoDono(cliente, extra.replace("?", Long.toString(id)));
		}
		return id;
	}

	private java.util.Map<String, Object> config(long cliente, long numero) {
		return linhasNoCliente(cliente,
				"SELECT nicho, nicho_versao, ia_instrucoes, ia_base, mensagem_transferencia FROM atendimento_config WHERE numero_id = ?", numero)
				.getFirst();
	}

	@Test
	void cai3_1_aprovar_cria_o_agente_dos_numeros_que_o_cliente_ja_tem() {
		var p = pendenteEnviado();
		long numero = semearNumero(p.clienteId());
		var r = aprovar(p.clienteId());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);

		var modelo = camadas.segmentoPublicado("estetica").orElseThrow();
		var c = config(p.clienteId(), numero);
		assertThat(c.get("nicho")).isEqualTo("estetica");
		assertThat(linhasNoCliente(p.clienteId(), "SELECT modo FROM atendimento_config WHERE numero_id = ?", numero).getFirst().get("modo"))
				.as("o número nasce desligado")
				.isEqualTo("desligado");
		assertThat(((Number) c.get("nicho_versao")).intValue()).as("grava a versão do modelo usada").isEqualTo(modelo.versao());
		assertThat(c.get("ia_instrucoes")).isEqualTo(modelo.instrucoes());
		assertThat((String) c.get("ia_base")).isNotBlank();
		assertThat(c.get("mensagem_transferencia")).isEqualTo(modelo.mensagemTransferencia());
		var retomada = linhasNoCliente(p.clienteId(), "SELECT ligada FROM retomada_config WHERE numero_id = ?", numero);
		assertThat(retomada).hasSize(1);
		assertThat(retomada.getFirst().get("ligada")).as("a retomada nasce desligada").isEqualTo(false);
	}

	@Test
	void cai3_1_o_numero_criado_depois_da_aprovacao_tambem_nasce_do_modelo() {
		var p = pendenteEnviado();
		assertThat(status(aprovar(p.clienteId()))).isEqualTo(200);
		long numero = semearNumero(p.clienteId());
		ForaDoContexto.executar(() -> ContextoDoCliente.executar(new IdDoCliente(p.clienteId()), () -> eventos.publishEvent(new NumeroCriado(numero))));
		var c = config(p.clienteId(), numero);
		assertThat(c.get("nicho")).isEqualTo("estetica");
		assertThat(c.get("ia_instrucoes")).isEqualTo(camadas.segmentoPublicado("estetica").orElseThrow().instrucoes());
	}

	@Test
	void o_que_o_cliente_ja_escreveu_nao_e_sobrescrito_e_quem_ja_tem_nicho_fica_como_esta() {
		var p = pendenteEnviado();
		long comTexto = semearNumero(p.clienteId(),
				"INSERT INTO atendimento_config (numero_id, modo, atualizado_em, ia_instrucoes) VALUES (?, 'desligado', now(), 'Texto do próprio cliente')");
		long ligado = semearNumero(p.clienteId(),
				"INSERT INTO atendimento_config (numero_id, modo, atualizado_em, ia_instrucoes, nicho, nicho_versao) VALUES (?, 'desligado', now(), 'Já ligado', 'estetica', 1)");
		assertThat(status(aprovar(p.clienteId()))).isEqualTo(200);

		var a = config(p.clienteId(), comTexto);
		assertThat(a.get("ia_instrucoes")).isEqualTo("Texto do próprio cliente");
		assertThat(a.get("nicho")).isEqualTo("estetica");
		assertThat((String) a.get("ia_base")).as("o vazio é preenchido").isNotBlank();
		var b = config(p.clienteId(), ligado);
		assertThat(b.get("ia_instrucoes")).isEqualTo("Já ligado");
		assertThat(b.get("ia_base")).isNull();
	}

	@Test
	void falha_ao_copiar_o_modelo_nao_derruba_a_aprovacao_nem_a_criacao_do_numero() {
		var p = pendenteEnviado();
		long existente = semearNumero(p.clienteId());
		org.mockito.Mockito.doThrow(new IllegalStateException("falha de teste")).when(aplicacao).aplicar(org.mockito.ArgumentMatchers.anyLong(),
				org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.any(),
				org.mockito.ArgumentMatchers.anyBoolean());
		var r = aprovar(p.clienteId());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("ativo");
		assertThat(config(p.clienteId(), existente).get("nicho")).as("sem agente, mas o número e a configuração existem").isNull();

		long novo = semearNumero(p.clienteId());
		ForaDoContexto.executar(() -> ContextoDoCliente.executar(new IdDoCliente(p.clienteId()), () -> eventos.publishEvent(new NumeroCriado(novo))));
		assertThat(config(p.clienteId(), novo).get("nicho")).isNull();
	}

	@Test
	void falha_no_tratamento_do_evento_de_aprovacao_nao_desfaz_a_aprovacao() {
		var p = pendenteEnviado();
		semearNumero(p.clienteId());
		org.mockito.Mockito.doThrow(new IllegalStateException("falha de teste")).when(agente).nascer(org.mockito.ArgumentMatchers.anyLong());
		var r = aprovar(p.clienteId());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("ativo");
		assertThat(escalarNaCamada(Boolean.class, "SELECT aprovado_em IS NOT NULL FROM equipe.ativacao WHERE cliente_id = ?", p.clienteId())).isTrue();
	}

	@Test
	void o_cliente_sem_ativacao_a_instalacao_nao_ganha_agente() {
		long numero = semearNumero(1);
		ForaDoContexto.executar(() -> ContextoDoCliente.executar(new IdDoCliente(1), () -> eventos.publishEvent(new NumeroCriado(numero))));
		var c = config(1, numero);
		assertThat(c.get("nicho")).isNull();
		assertThat(c.get("ia_instrucoes")).isNull();
	}
}
