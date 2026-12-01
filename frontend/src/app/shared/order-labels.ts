const paymentMethods: Record<string, string> = {
  PIX: 'PIX',
  BOLETO: 'Boleto',
  CREDIT_CARD: 'Cartão de crédito',
  LEGACY: 'Pedido antigo',
};

export const orderSteps = [
  { status: 'CONFIRMED', label: 'Pedido confirmado' },
  { status: 'AWAITING_PAYMENT', label: 'Aguardando pagamento' },
  { status: 'PAID', label: 'Pagamento aprovado' },
  { status: 'PROCESSING', label: 'Em preparação' },
  { status: 'SHIPPED', label: 'A caminho' },
  { status: 'DELIVERED', label: 'Entregue' },
] as const;

const paymentStatuses: Record<string, string> = {
  PENDING: 'Aguardando pagamento',
  SIMULATED_APPROVED: 'Aprovado',
};

export const orderLabels = {
  method: (value: string) => paymentMethods[value] ?? value,
  status: (value: string) => orderSteps.find((step) => step.status === value)?.label ?? value,
  payment: (value: string) => paymentStatuses[value] ?? value,
};
