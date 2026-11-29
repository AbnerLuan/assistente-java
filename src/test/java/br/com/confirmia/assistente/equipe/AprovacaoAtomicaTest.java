package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.base.equipe.cobranca.RepositorioDaCobranca;
import br.com.confirmia.assistente.base.teste.BaseDaAtivacao;

/** Spec B, CAB.6: se criar a assinatura falha depois de liberar o cliente, a aprovação inteira desfaz (cliente pendente, ativação sem decisão, sem assinatura). */
class AprovacaoAtomicaTest extends BaseDaAtivacao {

	@MockitoSpyBean
	private RepositorioDaCobranca repositorio;

	@Test
	void cab6_falha_ao_criar_a_assinatura_desfaz_a_aprovacao() {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		garantirOPlanoDaAprovacao();
		doThrow(new IllegalStateException("falha de teste")).when(repositorio).inserirAssinatura(anyLong(), anyLong(), anyString(), any(), anyLong());
		carteiro.zerar();

		assertThatThrownBy(() -> aprovar(p.clienteId())).hasRootCauseMessage("falha de teste");
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("pendente");
		assertThat(escalarNaCamada(Boolean.class, "SELECT aprovado_em IS NULL FROM equipe.ativacao WHERE cliente_id = ?", p.clienteId())).isTrue();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.assinatura WHERE cliente_id = ?", p.clienteId())).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.conta WHERE cliente_id = ?", p.clienteId())).isZero();
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM painel_permissao")).isZero();
		assertThat(carteiro.enviados()).as("sem e-mail de conta ativada").isEmpty();
	}
}
