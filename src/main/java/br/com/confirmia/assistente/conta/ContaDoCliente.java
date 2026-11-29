package br.com.confirmia.assistente.conta;

import java.util.HashSet;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.avisos.ConfirmacaoDoAceite;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.provisionamento.Aprovacao;
import br.com.confirmia.assistente.base.equipe.provisionamento.FormularioDeAtivacao;
import br.com.confirmia.assistente.base.equipe.provisionamento.AceitesDoCadastro.AceiteDoPedido;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.termos.DocumentosVigentes;
import br.com.confirmia.assistente.base.termos.RegistroDeAceites;

/**
 * O que o cliente faz na própria conta (spec C, C1 e C3): aceitar os termos vigentes e preencher e enviar o formulário de ativação. O responsável é o primeiro usuário do cliente (o que o provisionamento criou: o de
 * menor id); a equipe registra o aceite manual por outra rota.
 */
@Component
@NoPerfilAtendimento
class ContaDoCliente {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	/** Um documento que o corpo do pedido quer aceitar. */
	record Pedido(String documento, String versao) {
	}

	private final JdbcClient jdbc;
	private final TransactionTemplate transacao;
	private final DocumentosVigentes termos;
	private final RegistroDeAceites aceites;
	private final ConfirmacaoDoAceite confirmacao;
	private final FormularioDeAtivacao formulario;
	private final Aprovacao aprovacao;

	ContaDoCliente(JdbcClient jdbc, TransactionTemplate transacao, DocumentosVigentes termos, RegistroDeAceites aceites, ConfirmacaoDoAceite confirmacao,
			FormularioDeAtivacao formulario, Aprovacao aprovacao) {
		this.jdbc = jdbc;
		this.transacao = transacao;
		this.termos = termos;
		this.aceites = aceites;
		this.confirmacao = confirmacao;
		this.formulario = formulario;
		this.aprovacao = aprovacao;
	}

	/**
	 * Registra o aceite de cada documento pedido (todos ou nenhum). {@code 403 "responsavel"} se quem pede não é o responsável; {@code 422} se o documento não existe,
	 * se a versão não é a vigente ou se o mesmo documento vem duas vezes.
	 */
	void aceitar(@Nullable Long usuarioId, List<Pedido> pedidos, @Nullable String ip, @Nullable String agente) {
		if (usuarioId == null || !ehResponsavel(usuarioId)) {
			throw new ErroHttp(403, "responsavel");
		}
		var vistos = new HashSet<String>();
		for (Pedido pedido : pedidos) {
			var vigente = termos.vigente(pedido.documento());
			if (vigente.isEmpty() || !vigente.get().versao().equals(pedido.versao())) {
				throw new ErroHttp(422, "A versão " + pedido.versao() + " de " + pedido.documento() + " não é a vigente");
			}
			if (!vistos.add(pedido.documento())) {
				throw new ErroHttp(422, "O documento " + pedido.documento() + " aparece mais de uma vez");
			}
		}
		var novos = new java.util.ArrayList<Long>();
		transacao.executeWithoutResult(status -> pedidos.forEach(p -> aceites
				.gravar(p.documento(), p.versao(), RegistroDeAceites.PAINEL, usuarioId, ip, agente, null, null).idNovo().ifPresent(novos::add)));
		// Depois de gravado (a transação já fechou): uma falha do e-mail nunca desfaz o aceite (spec J, D2)
		confirmacao.confirmar(novos);
	}

	/** Um documento vigente com versão nova que o cliente ainda não aceitou. */
	record AceitePendente(String documento, String titulo, String versao) {
	}

	/** A situação do cliente do contexto e o que falta (spec C, C2, D8): a tela descobre por aqui que o cadastro está aguardando ativação. */
	record Situacao(String situacao, String formulario, List<AceitePendente> aceitesPendentes) {
	}

	/**
	 * {@code situacao}: a do cliente ({@code pendente}, {@code ativo}...). {@code formulario}: {@code nenhum}, {@code rascunho} ou {@code enviado} (o formulário de ativação, C3). {@code aceites_pendentes}: os
	 * documentos vigentes com {@code exige_novo_aceite} cuja versão vigente o cliente ainda não aceitou, mas de que já aceitou uma versão anterior (a versão nova que pede novo aceite;
	 * o que nunca foi aceito é do formulário de ativação).
	 */
	Situacao situacao() {
		String situacao = jdbc.sql("SELECT situacao FROM cliente").query(String.class).single();
		var aceitos = jdbc.sql("SELECT documento, versao FROM aceite").query((rs, i) -> new String[]{rs.getString(1), rs.getString(2)}).list();
		var pendentes = new java.util.ArrayList<AceitePendente>();
		for (var vigente : termos.vigentes()) {
			boolean jaAceitouAlgumaVersao = aceitos.stream().anyMatch(a -> a[0].equals(vigente.codigo()));
			boolean aceitouAVigente = aceitos.stream().anyMatch(a -> a[0].equals(vigente.codigo()) && a[1].equals(vigente.versao()));
			if (vigente.exigeNovoAceite() && jaAceitouAlgumaVersao && !aceitouAVigente) {
				pendentes.add(new AceitePendente(vigente.codigo(), vigente.titulo(), vigente.versao()));
			}
		}
		return new Situacao(situacao, formulario.estado().valor(), pendentes);
	}

	/** O formulário de ativação do cliente (qualquer usuário dele vê) e os documentos que o envio aceita, na versão vigente. */
	record Ativacao(FormularioDeAtivacao.Formulario formulario, List<AceitePendente> aceitesDoEnvio) {
	}

	Ativacao ativacao() {
		return new Ativacao(formulario.ler(), documentosDoEnvio());
	}

	/** Guarda o rascunho. Só o responsável, e só com o cliente {@code pendente} ({@code 409 cliente_nao_pendente}); formulário enviado dá {@code 409 formulario_enviado}. */
	Ativacao salvarRascunho(@Nullable Long usuarioId, java.util.Map<String, String> respostas) {
		exigirResponsavelPendente(usuarioId);
		return new Ativacao(formulario.salvar(respostas), documentosDoEnvio());
	}

	/**
	 * Envia o formulário uma vez, com o aceite dos quatro documentos do envio (D8): marca o envio e grava os aceites numa transação só e então avisa a equipe por e-mail (D20; o aviso
	 * nunca derruba o envio). {@code 409 formulario_enviado} se já foi enviado, {@code 422} se faltar campo obrigatório ou aceite, ou se a versão não for a vigente.
	 */
	Ativacao enviar(@Nullable Long usuarioId, List<AceiteDoPedido> pedidos, @Nullable String ip, @Nullable String agente) {
		exigirResponsavelPendente(usuarioId);
		if (formulario.estado() == FormularioDeAtivacao.Estado.ENVIADO) {
			throw new ErroHttp(409, "formulario_enviado");
		}
		var vistos = new HashSet<String>();
		for (AceiteDoPedido pedido : pedidos) {
			var vigente = termos.vigente(pedido.documento());
			if (!FormularioDeAtivacao.DOCUMENTOS_DO_ENVIO.contains(pedido.documento()) || vigente.isEmpty() || !vigente.get().versao().equals(pedido.versao())
					|| !vistos.add(pedido.documento())) {
				throw new ErroHttp(422,
						"Os aceites do envio são " + String.join(", ", FormularioDeAtivacao.DOCUMENTOS_DO_ENVIO) + ", na versão vigente, uma vez cada");
			}
		}
		if (!vistos.containsAll(FormularioDeAtivacao.DOCUMENTOS_DO_ENVIO)) {
			throw new ErroHttp(422, "Aceite os documentos para enviar: " + String.join(", ", FormularioDeAtivacao.DOCUMENTOS_DO_ENVIO));
		}
		var enviado = java.util.Objects.requireNonNull(transacao.execute(status -> {
			var marcado = formulario.marcarEnviado();
			pedidos.forEach(p -> aceites.registrar(p.documento(), p.versao(), RegistroDeAceites.PAINEL, usuarioId, ip, agente, null, null));
			return marcado;
		}));
		try {
			aprovacao.avisarEnvioDoFormulario(enviado.respostas().getOrDefault(FormularioDeAtivacao.NOME_DA_CLINICA, "Um cliente"));
		}
		catch (RuntimeException semAviso) {
			LOG.warn("O aviso do formulário enviado não saiu ({})", semAviso.getClass().getSimpleName());
		}
		return new Ativacao(enviado, List.of());
	}

	private List<AceitePendente> documentosDoEnvio() {
		return FormularioDeAtivacao.DOCUMENTOS_DO_ENVIO.stream().map(termos::vigente).flatMap(java.util.Optional::stream)
				.map(v -> new AceitePendente(v.codigo(), v.titulo(), v.versao())).toList();
	}

	private void exigirResponsavelPendente(@Nullable Long usuarioId) {
		if (usuarioId == null || !ehResponsavel(usuarioId)) {
			throw new ErroHttp(403, "responsavel");
		}
		if (!"pendente".equals(jdbc.sql("SELECT situacao FROM cliente").query(String.class).single())) {
			throw new ErroHttp(409, "cliente_nao_pendente");
		}
	}

	/** Cliente {@code pendente}: ainda não há permissões (a aprovação as dá), então o responsável é o primeiro usuário, como no formulário de ativação. */
	boolean responsavelDoPendente(long usuarioId) {
		return "pendente".equals(jdbc.sql("SELECT situacao FROM cliente").query(String.class).single()) && ehResponsavel(usuarioId);
	}

	private boolean ehResponsavel(long usuarioId) {
		Long primeiro = jdbc.sql("SELECT min(id) FROM painel_usuario").query(Long.class).single();
		return primeiro != null && primeiro == usuarioId;
	}
}
