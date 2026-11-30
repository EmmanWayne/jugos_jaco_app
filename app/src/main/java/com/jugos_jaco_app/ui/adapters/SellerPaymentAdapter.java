package com.jugos_jaco_app.ui.adapters;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.jugos_jaco_app.R;
import com.jugos_jaco_app.ui.models.Payment;
import com.jugos_jaco_app.ui.utilities.DateFormats;
import com.jugos_jaco_app.ui.utilities.MoneyFormat;

import java.util.ArrayList;
import java.util.List;

/**
 * Lista de abonos del vendedor: negocio, cliente, referencia de la cuenta por cobrar,
 * monto, fecha y método de pago.
 */
public class SellerPaymentAdapter extends RecyclerView.Adapter<SellerPaymentAdapter.ViewHolder> {

    private final List<Payment> payments = new ArrayList<>();

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_seller_payment, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        holder.bind(payments.get(position));
    }

    @Override
    public int getItemCount() {
        return payments.size();
    }

    public void submitList(List<Payment> newPayments) {
        payments.clear();
        payments.addAll(newPayments);
        notifyDataSetChanged();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        private final TextView tvBusinessName;
        private final TextView tvPaymentAmount;
        private final TextView tvClientName;
        private final TextView tvAccountReference;
        private final TextView tvPaymentDateMethod;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvBusinessName = itemView.findViewById(R.id.tvBusinessName);
            tvPaymentAmount = itemView.findViewById(R.id.tvPaymentAmount);
            tvClientName = itemView.findViewById(R.id.tvClientName);
            tvAccountReference = itemView.findViewById(R.id.tvAccountReference);
            tvPaymentDateMethod = itemView.findViewById(R.id.tvPaymentDateMethod);
        }

        void bind(Payment payment) {
            String business = payment.getBusinessName();
            String client = payment.getClientName();

            // Si no hay negocio, el cliente pasa al título para no dejar una línea vacía.
            if (!TextUtils.isEmpty(business)) {
                tvBusinessName.setText(business);
                setOptionalText(tvClientName, client);
            } else {
                tvBusinessName.setText(TextUtils.isEmpty(client) ? "Cliente sin nombre" : client);
                tvClientName.setVisibility(View.GONE);
            }

            tvPaymentAmount.setText(MoneyFormat.lempiras(payment.getAmount()));
            tvAccountReference.setText(buildReference(payment));

            String date = DateFormats.apiToDisplay(payment.getPaymentDate());
            String method = payment.getPaymentMethod();
            tvPaymentDateMethod.setText(TextUtils.isEmpty(method) ? date : date + " · " + method);
        }

        private static String buildReference(Payment payment) {
            Integer accountId = payment.getAccountReceivableId();
            String accountName = payment.getAccountReceivableName();
            StringBuilder reference = new StringBuilder("Ref.");
            if (accountId != null) {
                reference.append(" #").append(accountId);
            }
            if (!TextUtils.isEmpty(accountName)) {
                reference.append(accountId != null ? " · " : " ").append(accountName);
            }
            return reference.length() == "Ref.".length() ? "Ref. no disponible" : reference.toString();
        }

        private static void setOptionalText(TextView view, String text) {
            if (TextUtils.isEmpty(text)) {
                view.setVisibility(View.GONE);
            } else {
                view.setText(text);
                view.setVisibility(View.VISIBLE);
            }
        }
    }
}
